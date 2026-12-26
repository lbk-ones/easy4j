package io.github.lbkones.nacosdubbo3;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import io.github.lbkones.base.diagnostics.Easy4jFailureAnalyzer;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.configapi.ConfigCenterFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 使用实际 Spring 环境和受控 SDK 回调复现订阅边界。
 * 无需外部 Nacos，静态工厂替身在每个用例退出时恢复。
 */
class NacosEnvironmentTest {

    /**
     * 首个文件引用后一个文件的端口。验证跨文件重算、按键订阅、
     * 删除回退和相同 Data ID 重复声明只注册一份监听。
     *
     * @throws Exception 模拟客户端加载或读取异步订阅失败
     */
    @Test
    void subscriptionsFollowCrossFileChanges() throws Exception {
        MockEnvironment env = new MockEnvironment()
                .withProperty("easy4j.nacos-config-url", "server:8848")
                .withProperty("easy4j.nacos-config-strict", "true")
                .withProperty("easy4j.data-ids", "app.properties,common.yaml,common.yaml");
        ConfigService client = mock(ConfigService.class);
        var callback = new AtomicReference<Listener>();
        when(client.getConfigAndSignListener(eq("app.properties"), anyString(), eq(5000L), any()))
                .thenReturn("easy4j.server-port=${probe.port:8080}");
        when(client.getConfigAndSignListener(eq("common.yaml"), anyString(), eq(5000L), any()))
                .thenAnswer(call -> {
                    callback.set(call.getArgument(3));
                    return "probe:\n  port: 9020";
                });
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(client);
            new EnvironmentInit().postProcessEnvironment(env, new SpringApplication());
            var changes = new LinkedBlockingQueue<String>();
            var center = ConfigCenterFactory.get(env);
            assertEquals("9020", center.subscribe("server.port", (key, value, kind) -> changes.add(value)));
            callback.get().receiveConfigInfo("probe.port: 9040");
            assertEquals("9040", changes.poll(3, TimeUnit.SECONDS));
            assertEquals("9040", env.getProperty("server.port"));
            callback.get().receiveConfigInfo("");
            assertEquals("8080", changes.poll(3, TimeUnit.SECONDS));
            assertNull(center.get("probe.port"));
            verify(client).getConfigAndSignListener(eq("common.yaml"), anyString(), eq(5000L), any());
        } finally {
            EnvironmentResource.close(null, env);
        }
    }

    /**
     * 从 properties 和 YAML 分别读取相同简写，验证公共凭据、独立注册连接、
     * 单独配置中心的分项和带冒号的密码都能绑定到对应客户端。
     *
     * @throws Exception 配置文件无法读取
     */
    @Test
    void equivalentLocalFiles() throws Exception {
        String properties = """
                easy4j.nacos-url=main:8848@base:pass
                easy4j.nacos-discovery-url=registry:8848@writer:p@ss:word
                easy4j.nacos-config-url=config:8848
                easy4j.nacos-config-username=reader
                easy4j.nacos-namespace=testing
                """;
        String yaml = """
                easy4j:
                  nacos-url: "main:8848@base:pass"
                  nacos-discovery-url: "registry:8848@writer:p@ss:word"
                  nacos-config-url: "config:8848"
                  nacos-config-username: reader
                  nacos-namespace: testing
                """;
        for (var source : List.of(
                new PropertiesPropertySourceLoader().load("properties",
                        new ByteArrayResource(properties.getBytes(StandardCharsets.UTF_8))).get(0),
                new YamlPropertySourceLoader().load("yaml",
                        new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8))).get(0))) {
            MockEnvironment env = new MockEnvironment();
            env.getPropertySources().addFirst(source);
            var processor = new EnvironmentInit();
            processor.postProcessEnvironment(env, new SpringApplication());
            assertEquals("nacos://registry:8848", env.getProperty("dubbo.registry.address"));
            assertEquals("writer", env.getProperty("dubbo.registry.username"));
            assertEquals("p@ss:word", env.getProperty("dubbo.registry.password"));
            Properties config = processor.getPropertiesFromEnv(null);
            assertEquals("config:8848", config.getProperty(PropertyKeyConst.SERVER_ADDR));
            assertEquals("reader", config.getProperty(PropertyKeyConst.USERNAME));
            assertEquals("pass", config.getProperty(PropertyKeyConst.PASSWORD));
            assertEquals("testing", config.getProperty(PropertyKeyConst.NAMESPACE));
        }
    }

    /**
     * 已有 Spring Cloud Nacos 连接可提供缺省值，Easy4j 对应键优先。
     */
    @Test
    void existingCloudAliasesAreUsedAsFallbacks() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.cloud.nacos.server-addr", "main:8848@base:pass")
                .withProperty("spring.cloud.nacos.discovery.server-addr", "discovery:8848")
                .withProperty("spring.cloud.nacos.discovery.namespace", "cloud")
                .withProperty("easy4j.nacos-discovery-namespace", "explicit")
                .withProperty("spring.cloud.nacos.config.server-addr", "config:8848@user:secret");
        var processor = new EnvironmentInit();
        processor.postProcessEnvironment(env, new SpringApplication());
        assertEquals("nacos://discovery:8848", env.getProperty("dubbo.registry.address"));
        assertEquals("base", env.getProperty("dubbo.registry.username"));
        assertEquals("explicit", env.getProperty("dubbo.registry.parameters.namespace"));
        assertEquals("user", processor.getPropertiesFromEnv(null).getProperty(PropertyKeyConst.USERNAME));
    }

    /**
     * Dubbo 原生地址支持后置简写，保留常规前置认证形式及无关协议。
     */
    @Test
    void nativeAddressesKeepAuthenticationSeparate() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("dubbo.registries.orders.address", "nacos://registry:8848@writer:p:a")
                .withProperty("dubbo.registries.legacy.address", "nacos://old:token@registry:8848")
                .withProperty("dubbo.registries.numeric.address", "nacos://old:1234@registry:8848")
                .withProperty("dubbo.registries.shortcut.address", "nacos://registry:8848@writer:123456")
                .withProperty("dubbo.config-center.address", "nacos://config:8848@reader:")
                .withProperty("dubbo.metadata-report.address", "nacos://meta:8848@user:pwd");
        new EnvironmentInit().postProcessEnvironment(env, new SpringApplication());
        assertEquals("nacos://registry:8848", env.getProperty("dubbo.registries.orders.address"));
        assertEquals("p:a", env.getProperty("dubbo.registries.orders.password"));
        assertEquals("nacos://old:token@registry:8848", env.getProperty("dubbo.registries.legacy.address"));
        assertEquals("nacos://old:1234@registry:8848", env.getProperty("dubbo.registries.numeric.address"));
        assertNull(env.getProperty("dubbo.registries.numeric.username"));
        assertEquals("123456", env.getProperty("dubbo.registries.shortcut.password"));
        assertEquals("", env.getProperty("dubbo.config-center.password"));
        assertEquals("nacos://meta:8848", env.getProperty("dubbo.metadata-report.address"));
        assertEquals("user", env.getProperty("dubbo.metadata-report.username"));
    }

    /**
     * 单独启用注册中心时不创建配置客户端，独立连接的凭据不能拼入地址。
     */
    @Test
    void discoveryDoesNotRequireConfiguration() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("easy4j.nacos-url", "shared:8848@common:secret")
                .withProperty("easy4j.nacos-discovery-url", "one:8848,two:8848@reader:p:a")
                .withProperty("easy4j.nacos-discovery-namespace", "test-space")
                .withProperty("easy4j.nacos-discovery-group", "test-group");
        try (var factory = mockStatic(NacosFactory.class)) {
            new EnvironmentInit().postProcessEnvironment(env, new SpringApplication());
            assertEquals("nacos://one:8848,two:8848", env.getProperty("dubbo.registry.address"));
            assertEquals("reader", env.getProperty("dubbo.registry.username"));
            assertEquals("p:a", env.getProperty("dubbo.registry.password"));
            assertEquals("test-space", env.getProperty("dubbo.registry.parameters.namespace"));
            assertEquals("test-group", env.getProperty("dubbo.registry.group"));
            factory.verifyNoInteractions();
        }
    }

    /**
     * 原生注册配置和空环境均不能被自动填充的 Nacos 连接污染。
     */
    @Test
    void nativeRegistriesAndEmptyEnvironmentAreRespected() {
        for (String key : new String[]{"dubbo.registry.address", "dubbo.registries.local.address"}) {
            MockEnvironment env = new MockEnvironment().withProperty(key, "N/A")
                    .withProperty("easy4j.nacos-url", "server:8848@user:password");
            new EnvironmentInit().postProcessEnvironment(env, new SpringApplication());
            assertEquals("N/A", env.getProperty(key));
            assertNull(env.getProperty("dubbo.registry.password"));
            assertFalse(env.getPropertySources().contains(EnvironmentInit.NACOS_HOST));
        }
        MockEnvironment empty = new MockEnvironment();
        new EnvironmentInit().postProcessEnvironment(empty, new SpringApplication());
        assertNull(empty.getProperty("dubbo.registry.address"));
    }

    /**
     * 只有旧版公共文件时同样订阅。测试先于初次读取返回的推送、非法更新、
     * 删除后重发以及环境关闭后的迟到通知。
     *
     * @throws Exception 模拟 SDK 订阅或关闭失败
     */
    @Test
    void legacySubscriptionRetainsLatestValidSnapshot() throws Exception {
        MockEnvironment env = new MockEnvironment()
                .withProperty("config.url", "legacy:8848@user:pass")
                .withProperty("config.config-file", "shared.yaml");
        ConfigService client = mock(ConfigService.class);
        AtomicReference<Listener> callback = new AtomicReference<>();
        when(client.getConfigAndSignListener(eq("shared.yaml"), eq("DEFAULT_GROUP"), eq(5000L), any()))
                .thenAnswer(call -> {
                    Listener listener = call.getArgument(3);
                    callback.set(listener);
                    listener.receiveConfigInfo("app:\n  label: newest");
                    return "app:\n  label: old";
                });
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(client);
            EnvironmentInit processor = new EnvironmentInit();
            processor.postProcessEnvironment(env, new SpringApplication());
            Properties settings = processor.getPropertiesFromEnv("shared.yaml");
            assertEquals("legacy:8848", settings.getProperty(PropertyKeyConst.SERVER_ADDR));
            assertEquals("pass", settings.getProperty(PropertyKeyConst.PASSWORD));
            assertEquals("newest", env.getProperty("app.label"));
            callback.get().receiveConfigInfo("invalid: [");
            assertEquals("newest", env.getProperty("app.label"));
            callback.get().receiveConfigInfo("""
                    easy4j:
                      data-source-url: "jdbc:h2:mem:probe@sa:"
                      server-port: 9030
                      redis-enable: true
                      redis-connection-type: Single
                      redis-server-url: "cache:6379@client:ticket"
                    """);
            assertEquals("jdbc:h2:mem:probe", env.getProperty("spring.datasource.url"));
            assertEquals("", env.getProperty("spring.datasource.password"));
            assertEquals("9030", env.getProperty("server.port"));
            assertEquals("cache", env.getProperty("spring.data.redis.host"));
            assertEquals("ticket", env.getProperty("spring.data.redis.password"));
            callback.get().receiveConfigInfo(null);
            assertNull(env.getProperty("spring.datasource.url"));
            assertNull(env.getProperty("spring.data.redis.password"));
            assertNull(env.getProperty("app.label"));
            callback.get().receiveConfigInfo("app.label: restored");
            assertEquals("restored", env.getProperty("app.label"));
            EnvironmentResource.close(null, env);
            callback.get().receiveConfigInfo("app.label: late");
            assertNull(env.getProperty("app.label"));
            verify(client).shutDown();
        }
    }

    /**
     * 严格模式缺少地址时，诊断应列出本地地址配置键，且不尝试创建客户端。
     */
    @Test
    void strictModeReportsMissingAddress() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("easy4j.data-ids", "internal.properties")
                .withProperty("easy4j.nacos-config-strict", "true");
        try (var factory = mockStatic(NacosFactory.class)) {
            var failure = assertThrows(IllegalStateException.class,
                    () -> new EnvironmentInit().postProcessEnvironment(env, new SpringApplication()));
            var analysis = new Easy4jFailureAnalyzer().analyze(failure);
            assertNotNull(analysis);
            assertTrue(analysis.getDescription().contains("缺少配置中心地址"));
            assertTrue(analysis.getAction().contains("easy4j.nacos-config-url"));
            assertTrue(analysis.getAction().contains("easy4j.nacos-url"));
            assertTrue(analysis.getAction().contains("config.url"));
            assertFalse((analysis.getDescription() + analysis.getAction()).contains("internal.properties"));
            factory.verifyNoInteractions();
        }
    }

    /**
     * 同一 SDK 异常在严格模式下保留原因为调试提供线索，公开诊断不能带出凭据或文件名。
     * 切换到宽松模式后仍允许应用使用本地配置启动。
     */
    @Test
    void onlyStrictModeReportsClientFailure() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("easy4j.nacos-config-url", "server:8848@reader:secret")
                .withProperty("easy4j.data-ids", "internal.properties")
                .withProperty("easy4j.nacos-config-strict", "true");
        var denied = new NacosException(NacosException.NO_RIGHT, "rejected reader:secret");
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenThrow(denied);
            var failure = assertThrows(IllegalStateException.class,
                    () -> new EnvironmentInit().postProcessEnvironment(env, new SpringApplication()));
            assertSame(denied, failure.getCause());
            var analysis = new Easy4jFailureAnalyzer().analyze(failure);
            assertNotNull(analysis);
            assertTrue(analysis.getAction().contains("读取权限"));
            String report = analysis.getDescription() + analysis.getAction();
            assertFalse(report.contains("secret"));
            assertFalse(report.contains("server:8848"));
            assertFalse(report.contains("internal.properties"));

            env.setProperty("easy4j.nacos-config-strict", "false");
            new EnvironmentInit().postProcessEnvironment(env, new SpringApplication());
            assertFalse(env.getPropertySources().contains(EnvironmentInit.CLIENT));
        }
    }

    /**
     * 严格模式下第二项缺失、为空或包含非法 Unicode 转义时撤销第一项并关闭客户端。
     * 诊断提供文档排查步骤，同时保留底层异常且不展示文件清单或配置内容。
     *
     * @param content 第二份文档的初始内容，空引用表示文档不存在
     * @throws Exception 模拟配置服务读写失败
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "private-value=\\uXXXX")
    void strictFailureRollsBackAllSources(String content) throws Exception {
        MockEnvironment env = new MockEnvironment()
                .withProperty("easy4j.nacos-config-url", "server:8848")
                .withProperty("easy4j.nacos-config-group", "settings")
                .withProperty("easy4j.data-ids", "first.properties,missing?group=other")
                .withProperty("easy4j.nacos-config-strict", "true");
        ConfigService client = mock(ConfigService.class);
        when(client.getConfigAndSignListener(eq("first.properties"), eq("settings"), eq(5000L), any()))
                .thenReturn("partial=value");
        when(client.getConfigAndSignListener(eq("missing"), eq("other"), eq(5000L), any()))
                .thenReturn(content);
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(client);
            var failure = assertThrows(IllegalStateException.class,
                    () -> new EnvironmentInit().postProcessEnvironment(env, new SpringApplication()));
            assertNotNull(failure.getCause());
            var analysis = new Easy4jFailureAnalyzer().analyze(failure);
            assertNotNull(analysis);
            assertTrue(analysis.getAction().contains("easy4j.data-ids"));
            assertTrue(analysis.getAction().contains("easy4j.nacos-config-group"));
            assertTrue(analysis.getAction().contains("easy4j.nacos-config-file-extension"));
            String report = analysis.getDescription() + analysis.getAction();
            assertFalse(report.contains("first.properties"));
            assertFalse(report.contains("missing"));
            assertFalse(report.contains("private-value"));
            verify(client).getConfigAndSignListener(eq("missing"), eq("other"), eq(5000L), any());
            verify(client).shutDown();
            assertNull(env.getProperty("partial"));
        }
    }
}
