package io.github.lbkones.knife4jnacosagg;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingService;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 在 Boot 4 的 Jakarta 容器中提供 Knife4j 文档目录及实例内容。
 * 仅开放配置中声明的文档，服务地址通过注册中心发现，不接受请求指定的上游地址。
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = {"knife4j.enable-aggregation", "knife4j.nacos.enable"}, havingValue = "true")
public class NacosDocsAutoConfiguration {

    /**
     * 注册两个精确的文档路径，优先使用原有聚合凭据，兼容普通 Knife4j 的认证配置。
     *
     * @param environment 当前应用已经合并过的本地和 Nacos 属性
     * @return 由 Servlet 容器管理生命周期的文档入口
     */
    @Bean
    @ConditionalOnProperty(name = "easy4j.knife4j-nacos-aggregation", havingValue = "true", matchIfMissing = true)
    ServletRegistrationBean<DocsServlet> nacosDocsServlet(Environment environment) {
        var registration = new ServletRegistrationBean<>(new DocsServlet(environment),
                "/swagger-resources", "/swagger-instance");
        String auth = environment.getProperty("knife4j.basic-auth.enable", Boolean.class, false)
                ? "knife4j.basic-auth." : "knife4j.basic.";
        if (environment.getProperty(auth + "enable", Boolean.class, false)) {
            String user = environment.getProperty(auth + "username");
            String password = environment.getProperty(auth + "password");
            CheckUtils.checkNotTrue(StrUtil.isAllNotBlank(user, password), "请配置文档聚合的认证用户名和密码");
            registration.addInitParameter("enableBasicAuth", "true");
            registration.addInitParameter("username", user);
            registration.addInitParameter("password", password);
        }
        return registration;
    }

    /**
     * 复用 Easy4j 的 Basic 认证。每个应用和命名空间独立持有发现客户端，
     * 在首次读取指定文档时初始化，容器销毁 Servlet 时释放。
     */
    @Slf4j
    static final class DocsServlet extends Easy4jServlet {
        private final Environment environment;
        private final List<Map<String, String>> documents = ListTs.mutableListOf();
        private final Map<String, NamingService> clients = MapUtil.newHashMap();
        private final RestClient http;
        private final NacosPropetiesParse discovery;
        private final Properties connection;

        /**
         * 在启动阶段固定展示名称和文档编号。禁用重定向，避免文档端点将读取转发至未知服务。
         *
         * @param environment 当前应用的只读路由配置
         * @throws RuntimeException 显式启用注册中心或下游认证但未配置完整凭据
         */
        DocsServlet(Environment environment) {
            super("");
            this.environment = environment;
            discovery = NacosPropetiesParse.build(environment, false);
            connection = discoveryConnection();
            var transport = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build());
            transport.setReadTimeout(Duration.ofSeconds(10));
            http = RestClient.builder().requestFactory(transport).build();
            for (int i = 0; ; i++) {
                String prefix = "knife4j.nacos.routes[" + i + "].";
                String service = environment.getProperty(prefix + "service-name", environment.getProperty(prefix + "serviceName"));
                if (service == null) {
                    break;
                }
                if (StrUtil.isBlank(service)) {
                    continue;
                }
                if (environment.getProperty(prefix + "route-auth.enable", Boolean.class, false)) {
                    CheckUtils.checkNotTrue(StrUtil.isAllNotBlank(environment.getProperty(prefix + "route-auth.username"),
                            environment.getProperty(prefix + "route-auth.password")), "请配置下游文档的认证用户名和密码");
                }
                String name = StrUtil.blankToDefault(environment.getProperty(prefix + "name"), service);
                documents.add(Map.of("name", name, "location", "/swagger-instance?group=" + i,
                        "swaggerVersion", "3.0", "header", String.valueOf(i)));
            }
        }

        /**
         * 对接原生 Knife4j 的独立注册中心。指定独立地址时不将 Easy4j 的凭据发送到其他服务端。
         *
         * @return 只在当前 Servlet 使用的连接模板，缺少地址时保留空配置，读取文档时返回上游不可用
         * @throws RuntimeException 显式启用原生认证但未配置完整凭据
         */
        private Properties discoveryConnection() {
            String endpoint = environment.getProperty("knife4j.nacos.service-url");
            String auth = "knife4j.nacos.service-auth.";
            Boolean enabled = environment.getProperty(auth + "enable", Boolean.class);
            String user = null;
            String password = null;
            if (Boolean.TRUE.equals(enabled)) {
                user = environment.getProperty(auth + "username");
                password = environment.getProperty(auth + "password");
                CheckUtils.checkNotTrue(StrUtil.isAllNotBlank(user, password), "请配置文档注册中心的认证用户名和密码");
            } else if (enabled == null && StrUtil.isBlank(endpoint)) {
                user = discovery.getNacosDiscoveryUsername();
                password = discovery.getNacosDiscoveryPassword();
            }
            String address = StrUtil.blankToDefault(endpoint, discovery.getNacosDiscoveryUrl());
            return StrUtil.isBlank(address) ? new Properties()
                    : DocNacosAggEnvironment.connection(address, null, user, password);
        }

        /**
         * 先校验身份，再按目录返回内容。未知编号返回 404，上游不可用时返回 502。
         *
         * @param request 只接受 GET，group 必须为目录公布的编号
         * @param response 由容器持有的响应，保留原始 OpenAPI JSON 格式
         * @throws IOException 响应写入失败
         */
        @Override
        protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
            if (!authentication(request, response)) {
                return;
            }
            if (!"GET".equals(request.getMethod())) {
                response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
                return;
            }
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            if ("/swagger-resources".equals(request.getServletPath())) {
                response.getOutputStream().write(JacksonUtil.toBytes(documents));
                return;
            }
            String group = request.getParameter("group");
            if (!"/swagger-instance".equals(request.getServletPath())
                    || documents.stream().noneMatch(item -> item.get("header").equals(group))) {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            /*
             * 只用编号查配置，不将任意请求路径、参数、Cookie 或浏览器凭据转发给业务服务。
             */
            try {
                byte[] body = fetch("knife4j.nacos.routes[" + group + "].");
                if (body == null || body.length == 0) {
                    response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
                    return;
                }
                response.getOutputStream().write(body);
            } catch (NacosException | RestClientException | IllegalArgumentException | IllegalStateException failure) {
                log.warn("无法读取文档分组 {}", group, failure);
                response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
            }
        }

        /**
         * 从当前分组和集群选择健康实例，读取指定文档。只使用路由本身的下游认证配置。
         *
         * @param prefix 原生 Knife4j 路由属性前缀，已校验编号
         * @return 成功时返回文档原始字节，没有健康实例或无内容时返回空
         * @throws NacosException 服务发现失败
         */
        private byte[] fetch(String prefix) throws NacosException {
            String namespace = StrUtil.firstNonBlank(environment.getProperty(prefix + "namespace-id"),
                    discovery.getNacosDiscoveryNameSpace(), "public");
            String group = StrUtil.firstNonBlank(environment.getProperty(prefix + "group-name"),
                    discovery.getNacosDiscoveryGroup(), "DEFAULT_GROUP");
            String name = environment.getProperty(prefix + "service-name", environment.getProperty(prefix + "serviceName"));
            if (connection.isEmpty() || StrUtil.isBlank(name)) {
                return null;
            }
            /*
             * 无集群配置时使用 SDK 的不限定集群重载，避免将空串当成实际集群名。
             */
            var clusters = ListTs.splitToList(environment.getProperty(prefix + "clusters"), ",")
                    .stream().filter(StrUtil::isNotBlank).map(String::strip).toList();
            NamingService client = naming(namespace);
            var instance = clusters.isEmpty() ? client.selectOneHealthyInstance(name, group)
                    : client.selectOneHealthyInstance(name, group, clusters);
            if (instance == null) {
                return null;
            }
            String path = environment.getProperty(prefix + "service-path", "/");
            String location = environment.getProperty(prefix + "location", "/v3/api-docs");
            URI uri = UriComponentsBuilder.newInstance().scheme("http").host(instance.getIp()).port(instance.getPort())
                    .path("/").path(path).path("/").path(location).build().encode().toUri();
            var request = http.get().uri(uri).accept(MediaType.APPLICATION_JSON);
            if (environment.getProperty(prefix + "route-auth.enable", Boolean.class, false)) {
                request.headers(headers -> headers.setBasicAuth(
                        environment.getRequiredProperty(prefix + "route-auth.username"),
                        environment.getRequiredProperty(prefix + "route-auth.password"), StandardCharsets.UTF_8));
            }
            var result = request.retrieve().toEntity(byte[].class);
            return result.getStatusCode().is2xxSuccessful() ? result.getBody() : null;
        }

        /**
         * 串行创建发现客户端，避免并发请求分配多套连接。
         *
         * @param namespace 注册中心命名空间
         * @return 由当前 Servlet 持有的客户端
         * @throws NacosException 创建失败，不缓存失败结果
         */
        private synchronized NamingService naming(String namespace) throws NacosException {
            NamingService client = clients.get(namespace);
            if (client == null) {
                Properties options = new Properties();
                options.putAll(connection);
                options.setProperty(PropertyKeyConst.NAMESPACE, namespace);
                client = NacosFactory.createNamingService(options);
                clients.put(namespace, client);
            }
            return client;
        }

        /**
         * 容器停止时逐个释放命名客户端，单个命名空间的关闭异常不影响其余连接。
         */
        @Override
        public synchronized void destroy() {
            clients.forEach((namespace, client) -> {
                try {
                    client.shutDown();
                } catch (NacosException failure) {
                    log.warn("关闭文档聚合发现客户端失败，命名空间 {}", namespace, failure);
                }
            });
            clients.clear();
            super.destroy();
        }
    }
}
