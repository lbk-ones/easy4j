package io.github.lbkones.knife4jnacosagg;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import com.sun.net.httpserver.HttpServer;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.configapi.ConfigCenterFactory;
import io.github.lbkones.knife4jnacosagg.NacosDocsAutoConfiguration.DocsServlet;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 验证文档聚合的启动属性、Jakarta 认证及实例请求边界。
 * 每个用例独占模拟的 Nacos 工厂，真实 HTTP 仅访问本机临时服务，退出时释放全部资源。
 */
class NacosDocsTest {

    private static final String ROUTE = "knife4j.nacos.routes[0].";
    private static final String INSTANCE = "/swagger-instance";

    /**
     * 模拟 SCA 与聚合模块同时启用，刷新时仍带有完整的 Nacos 连接和 Data ID。
     * 验证副本既不重新读取文档，也不创建可能替换运行环境订阅中心的资源。
     */
    @Test
    void skipsDocumentLoadingAndSubscriptionsOnRefresh() {
        try (var context = new GenericApplicationContext(); var factory = mockStatic(NacosFactory.class);
             var centers = mockStatic(ConfigCenterFactory.class)) {
            context.refresh();
            EnvironmentResource.attach(context);
            var copy = new MockEnvironment().withProperty("easy4j.enable-sca", "true")
                    .withProperty("easy4j.nacos-url", "config:8848")
                    .withProperty("easy4j.data-ids", "routes.yaml");
            /*
             * 只传递 Spring Cloud 保留的默认属性源，确保通过运行上下文识别刷新。
             */
            copy.getPropertySources().addLast(
                    context.getEnvironment().getPropertySources().get(DefaultPropertiesPropertySource.NAME));
            var processor = new DocNacosAggEnvironment();
            processor.postProcessEnvironment(copy, new SpringApplication());
            factory.verifyNoInteractions();
            centers.verifyNoInteractions();
            assertFalse(copy.getPropertySources().contains(processor.getName()));
        }
    }

    /**
     * 三个开关任一显式关闭时，即使其余开关开启也不会读取远端配置或注册文档入口。
     *
     * @param disabled 本轮显式禁用的开关
     */
    @ParameterizedTest
    @ValueSource(strings = {"easy4j.knife4j-nacos-aggregation", "knife4j.enable-aggregation", "knife4j.nacos.enable"})
    void explicitDisableSkipsBothClientsAndServlet(String disabled) {
        var environment = new MockEnvironment().withProperty("easy4j.knife4j-nacos-aggregation", "true")
                .withProperty("knife4j.enable-aggregation", "true")
                .withProperty("knife4j.nacos.enable", "true").withProperty(disabled, "false");
        try (var factory = mockStatic(NacosFactory.class)) {
            new DocNacosAggEnvironment().postProcessEnvironment(environment, new SpringApplication());
            new WebApplicationContextRunner()
                    .withInitializer(context -> context.getEnvironment().merge(environment))
                    .withConfiguration(AutoConfigurations.of(NacosDocsAutoConfiguration.class))
                    .run(context -> {
                        assertNull(context.getStartupFailure());
                        assertFalse(context.containsBean("nacosDocsServlet"));
                    });
            factory.verifyNoInteractions();
        } finally {
            EnvironmentResource.close(null, environment);
        }
    }

    /**
     * 两份远程配置从索引零开始。显式空间和分组优先，缺省路由继承服务发现设置，
     * 只忽略相同定位的重复服务，保留两个集群与同名服务的不同命名空间。
     *
     * @throws Exception 配置客户端调用或关闭失败
     */
    @Test
    void mergesRemoteDocumentsAcrossNamespaces() throws Exception {
        var environment = new MockEnvironment().withProperty("easy4j.nacos-config-url", "config:8848@reader:pass")
                .withProperty("easy4j.nacos-config-namespace", "config-space")
                .withProperty("easy4j.nacos-discovery-namespace", "discovery-space")
                .withProperty("easy4j.nacos-discovery-group", "DISCOVERY")
                .withProperty("easy4j.data-ids", "one.yaml,two.properties");
        ConfigService config = mock(ConfigService.class);
        when(config.getConfig("one.yaml", "DEFAULT_GROUP", 10000)).thenReturn("""
                easy4j:
                  knife4j-nacos-routers:
                    - path: "orders?displayName::订单&nameSpaceId::billing&groupName::SALE&cluster::east"
                    - path: "orders?nameSpaceId::billing&groupName::SALE&cluster::east"
                    - path: "orders?nameSpaceId::billing&groupName::SALE&cluster::west"
                """);
        when(config.getConfig("two.properties", "DEFAULT_GROUP", 10000)).thenReturn("""
                easy4j.knife4jNacosRouters[0].path=orders
                """);
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenAnswer(call -> {
                Properties options = call.getArgument(0);
                assertEquals("config:8848", options.getProperty(PropertyKeyConst.SERVER_ADDR));
                assertEquals("config-space", options.getProperty(PropertyKeyConst.NAMESPACE));
                assertEquals("reader", options.getProperty(PropertyKeyConst.USERNAME));
                return config;
            });
            new DocNacosAggEnvironment().postProcessEnvironment(environment, new SpringApplication());
            verify(config).shutDown();
            assertEquals("订单", environment.getProperty(ROUTE + "name"));
            assertEquals("billing", environment.getProperty(ROUTE + "namespace-id"));
            assertEquals("SALE", environment.getProperty(ROUTE + "group-name"));
            assertEquals("east", environment.getProperty(ROUTE + "clusters"));
            assertEquals("west", environment.getProperty("knife4j.nacos.routes[1].clusters"));
            assertEquals("discovery-space", environment.getProperty("knife4j.nacos.routes[2].namespace-id"));
            assertEquals("DISCOVERY", environment.getProperty("knife4j.nacos.routes[2].group-name"));
            assertEquals("orders", environment.getProperty("springdoc.swagger-ui.urls[2].name"));
            assertEquals("/swagger-instance?group=2", environment.getProperty("springdoc.swagger-ui.urls[2].url"));
            assertNull(environment.getProperty("knife4j.nacos.routes[3].service-name"));
        } finally {
            EnvironmentResource.close(null, environment);
        }
    }

    /**
     * 数组下标超过一位时，按数字顺序关联服务、展示名称、文档编号和相同下标的认证配置。
     * 无序遍历或字符串排序都会让第十个下标的服务与其他下标交换位置。
     *
     * @throws Exception 模拟配置客户端调用失败
     */
    @Test
    void preservesNumericYamlIndexesForCredentials() throws Exception {
        var environment = new MockEnvironment().withProperty("easy4j.nacos-url", "config:8848")
                .withProperty("easy4j.data-ids", "routes.yaml");
        var yaml = new StringBuilder("easy4j:\n  knife4j-nacos-routers:\n");
        for (int index = 0; index < 12; index++) {
            yaml.append("    - path: \"service-").append(index).append("?displayName::docs-")
                    .append(index).append("\"\n");
            environment.setProperty("knife4j.nacos.routes[" + index + "].route-auth.username", "service-" + index);
        }
        ConfigService config = mock(ConfigService.class);
        when(config.getConfig("routes.yaml", "DEFAULT_GROUP", 10000)).thenReturn(yaml.toString());
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(config);
            new DocNacosAggEnvironment().postProcessEnvironment(environment, new SpringApplication());
            for (int index = 0; index < 12; index++) {
                String prefix = "knife4j.nacos.routes[" + index + "].";
                assertEquals(environment.getProperty(prefix + "route-auth.username"),
                        environment.getProperty(prefix + "service-name"));
                assertEquals("docs-" + index, environment.getProperty(prefix + "name"));
                assertEquals("/swagger-instance?group=" + index,
                        environment.getProperty("springdoc.swagger-ui.urls[" + index + "].url"));
            }
        } finally {
            EnvironmentResource.close(null, environment);
        }
    }

    /**
     * 配置中心缺少指定文档时保留根因、释放连接，不发布半份目录。
     *
     * @throws Exception 配置客户端调用失败
     */
    @Test
    void missingDocumentClosesConfigurationClient() throws Exception {
        var environment = new MockEnvironment().withProperty("easy4j.nacos-url", "config:8848")
                .withProperty("easy4j.data-ids", "missing.yaml");
        ConfigService config = mock(ConfigService.class);
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(config);
            var failure = assertThrows(IllegalStateException.class,
                    () -> new DocNacosAggEnvironment().postProcessEnvironment(environment, new SpringApplication()));
            assertTrue(failure.getCause().getMessage().contains("missing.yaml"));
            verify(config).shutDown();
            assertNull(environment.getProperty("knife4j.nacos.enable"));
        } finally {
            EnvironmentResource.close(null, environment);
        }
    }

    /**
     * 缺失或空白密码不能启用认证，避免入口回退到默认凭据或首次读取时才报错。
     *
     * @param prefix 入口、注册中心或下游服务的认证属性前缀
     */
    @ParameterizedTest
    @ValueSource(strings = {"knife4j.basic.", "knife4j.basic-auth.", "knife4j.nacos.service-auth.", ROUTE + "route-auth."})
    void requiresCompleteCredentials(String prefix) {
        var environment = new MockEnvironment().withProperty(ROUTE + "service-name", "orders")
                .withProperty(prefix + "enable", "true").withProperty(prefix + "username", "reader")
                .withProperty(prefix + "password", "  ");
        assertThrows(EasyException.class, () -> new NacosDocsAutoConfiguration().nacosDocsServlet(environment));
    }

    /**
     * 先认证再分发，请求参数只允许目录中的编号。未认证、错误方法、非法编号和目录请求均不访问 Nacos。
     *
     * @param prefix 原生聚合 Basic 认证或普通 Knife4j 的兼容认证前缀
     * @throws Exception Servlet 初始化或响应处理失败
     */
    @ParameterizedTest
    @ValueSource(strings = {"knife4j.basic.", "knife4j.basic-auth."})
    void authenticatesBeforeDiscovery(String prefix) throws Exception {
        var environment = new MockEnvironment().withProperty(ROUTE + "serviceName", "orders")
                .withProperty(ROUTE + "name", "  ").withProperty("knife4j.nacos.service-url", "discovery:8848")
                .withProperty(prefix + "enable", "true").withProperty(prefix + "username", "reader")
                .withProperty(prefix + "password", "pass:word");
        DocsServlet servlet = start(environment);
        try (var factory = mockStatic(NacosFactory.class)) {
            String auth = "Basic " + HttpHeaders.encodeBasicAuth("reader", "pass:word", StandardCharsets.UTF_8);
            var denied = request(servlet, "GET", "/swagger-resources", null, null);
            assertEquals(401, denied.getStatus());
            assertTrue(denied.getHeader("WWW-Authenticate").startsWith("Basic "));
            assertEquals(401, request(servlet, "GET", INSTANCE, "0", "Basic invalid!").getStatus());
            assertEquals(405, request(servlet, "POST", INSTANCE, "0", auth).getStatus());
            assertEquals(404, request(servlet, "GET", INSTANCE, null, auth).getStatus());
            for (String invalid : List.of("-1", "01", "1", "0].service-name", "http://localhost/")) {
                assertEquals(404, request(servlet, "GET", INSTANCE, invalid, auth).getStatus());
            }
            var catalog = request(servlet, "GET", "/swagger-resources", null, auth);
            assertEquals(200, catalog.getStatus());
            assertTrue(catalog.getContentAsString().contains("orders"));
            assertFalse(catalog.getContentAsString().contains("discovery:8848"));
            factory.verifyNoInteractions();
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 使用独立的原生注册地址及认证，验证未配置集群时不限定集群。
     * 下游只接收本路由凭据，原始 JSON 保持不变，空实例、发现异常和远端错误统一返回 502。
     *
     * @throws Exception 启动本地服务、模拟服务发现或 Servlet 请求失败
     */
    @Test
    void forwardsOnlyRouteCredentialsAndHandlesUpstreamFailure() throws Exception {
        var environment = new MockEnvironment().withProperty("knife4j.nacos.service-url", "http://registry:8848/nacos/")
                .withProperty("knife4j.nacos.service-auth.enable", "true")
                .withProperty("knife4j.nacos.service-auth.username", "naming")
                .withProperty("knife4j.nacos.service-auth.password", "naming-pass")
                .withProperty(ROUTE + "serviceName", "orders")
                .withProperty(ROUTE + "namespace-id", "business")
                .withProperty(ROUTE + "service-path", "/orders/")
                .withProperty(ROUTE + "route-auth.enable", "true")
                .withProperty(ROUTE + "route-auth.username", "service")
                .withProperty(ROUTE + "route-auth.password", "service-pass");
        var received = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] json = "{\"openapi\":\"3.1.0\"}".getBytes(StandardCharsets.UTF_8);
        server.createContext("/orders/v3/api-docs", exchange -> {
            try (exchange) {
                String previous = received.getAndSet(exchange.getRequestHeaders().getFirst("Authorization"));
                exchange.sendResponseHeaders(previous == null ? 200 : 503, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        server.start();
        NamingService naming = mock(NamingService.class);
        try (var factory = mockStatic(NacosFactory.class)) {
            new DocNacosAggEnvironment().postProcessEnvironment(environment, new SpringApplication());
            factory.verifyNoInteractions();
            factory.when(() -> NacosFactory.createNamingService(any(Properties.class))).thenAnswer(call -> {
                Properties options = call.getArgument(0);
                assertEquals("registry:8848", options.getProperty(PropertyKeyConst.SERVER_ADDR));
                assertEquals("business", options.getProperty(PropertyKeyConst.NAMESPACE));
                assertEquals("naming", options.getProperty(PropertyKeyConst.USERNAME));
                assertEquals("naming-pass", options.getProperty(PropertyKeyConst.PASSWORD));
                return naming;
            });
            Instance instance = new Instance();
            instance.setIp("127.0.0.1");
            instance.setPort(server.getAddress().getPort());
            when(naming.selectOneHealthyInstance("orders", "DEFAULT_GROUP"))
                    .thenReturn(instance, instance, null).thenThrow(new NacosException(500, "unavailable"));
            DocsServlet servlet = start(environment);
            try {
                var success = request(servlet, "GET", INSTANCE, "0", "Basic browser");
                assertEquals(200, success.getStatus());
                assertArrayEquals(json, success.getContentAsByteArray());
                assertEquals("Basic " + HttpHeaders.encodeBasicAuth("service", "service-pass", StandardCharsets.UTF_8),
                        received.get());
                for (int i = 0; i < 3; i++) {
                    assertEquals(502, request(servlet, "GET", INSTANCE, "0", null).getStatus());
                }
                factory.verify(() -> NacosFactory.createNamingService(any(Properties.class)), times(1));
            } finally {
                servlet.destroy();
            }
            verify(naming).shutDown();
        } finally {
            server.stop(0);
            EnvironmentResource.close(null, environment);
        }
    }

    /**
     * 原生认证显式关闭或单独指定服务器时，不得将 Easy4j 的通用凭据传给其他注册中心。
     * 命名空间、分组默认继承服务发现配置，忽略集群列表中的空段。
     *
     * @param separate 是否单独指定聚合注册中心地址
     * @throws Exception 模拟服务发现或 Servlet 请求失败
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void respectsRegistryCredentialBoundary(boolean separate) throws Exception {
        var environment = new MockEnvironment().withProperty("easy4j.nacos-url", "common:8848@common:secret")
                .withProperty("easy4j.nacos-discovery-namespace", "discovery")
                .withProperty("easy4j.nacos-discovery-group", "ORDERS")
                .withProperty(ROUTE + "service-name", "orders").withProperty(ROUTE + "clusters", "east, ,west");
        if (separate) {
            environment.setProperty("knife4j.nacos.service-url", "dedicated:8848");
        } else {
            environment.setProperty("knife4j.nacos.service-auth.enable", "false");
        }
        NamingService naming = mock(NamingService.class);
        DocsServlet servlet = start(environment);
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createNamingService(any(Properties.class))).thenAnswer(call -> {
                Properties options = call.getArgument(0);
                assertEquals(separate ? "dedicated:8848" : "common:8848", options.getProperty(PropertyKeyConst.SERVER_ADDR));
                assertEquals("discovery", options.getProperty(PropertyKeyConst.NAMESPACE));
                assertNull(options.getProperty(PropertyKeyConst.USERNAME));
                assertNull(options.getProperty(PropertyKeyConst.PASSWORD));
                return naming;
            });
            assertEquals(502, request(servlet, "GET", INSTANCE, "0", null).getStatus());
            verify(naming).selectOneHealthyInstance("orders", "ORDERS", List.of("east", "west"));
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 模拟容器传递 Servlet 注册参数，确保入口认证在实际初始化后生效。
     *
     * @param environment 本次应用的配置
     * @return 已初始化的 Servlet，调用方负责销毁
     * @throws ServletException Servlet 初始化失败
     */
    private DocsServlet start(MockEnvironment environment) throws ServletException {
        var registration = new NacosDocsAutoConfiguration().nacosDocsServlet(environment);
        var config = new MockServletConfig();
        registration.getInitParameters().forEach(config::addInitParameter);
        DocsServlet servlet = registration.getServlet();
        servlet.init(config);
        return servlet;
    }

    /**
     * 通过 Jakarta Servlet 的标准入口发送单个请求，保留原始响应供断言。
     *
     * @param servlet 当前用例持有的文档入口
     * @param method HTTP 方法
     * @param path 已映射的 Servlet 路径
     * @param group 文档编号，空值表示不发送
     * @param auth 浏览器的认证请求头，空值表示不发送
     * @return 已完成处理的模拟响应
     * @throws IOException 写入响应失败
     */
    private MockHttpServletResponse request(DocsServlet servlet, String method, String path,
                                           String group, String auth) throws IOException {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        if (group != null) {
            request.setParameter("group", group);
        }
        if (auth != null) {
            request.addHeader("Authorization", auth);
        }
        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }
}
