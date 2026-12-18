package io.github.lbkones.scastarter.example.nacos5;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.naming.NamingService;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.context.ContextPlugins;
import io.github.lbkones.context.api.sca.Easy4jNacosInvokerApi;
import io.github.lbkones.context.event.NacosServicesRegisterEvent;
import io.github.lbkones.configapi.ConfigCenterFactory;
import io.github.lbkones.scregistrynacos.NamingServerInvoker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用标准 SCA 启动入口验证配置推送和服务发现。仅连接显式指定的本机独立 Nacos，
 * 每轮使用随机分组和服务名。应用负责注销实例，测试负责关闭观察客户端并清理样本。
 */
@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_NACOS", matches = "127[.]0[.]0[.]1:[0-9]+")
class ScaNacosLifecycleTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(25);
    private static final String KEY = "orders.banner";

    /**
     * 先发布配置，启动后通过独立客户端和 Spring Cloud 检查实际注册。
     * 推送新值与删除时同时验证业务订阅、环境和按服务名调用的结果。
     *
     * @throws Exception Nacos 客户端交互失败或本地应用启动失败
     */
    @Test
    void refreshesAndDeregistersOnClose() throws Exception {
        String address = System.getenv("EASY4J_TEST_NACOS");
        String run = UUID.randomUUID().toString().replace("-", "");
        String service = "orders-" + run;
        String alias = "invoices-" + run;
        String group = "CONFIG_" + run;
        String registry = "REGISTRY_" + run;
        String dataId = service + ".properties";
        Properties properties = new Properties();
        properties.setProperty("serverAddr", address);
        properties.setProperty("namespace", "public");
        ConfigService config = NacosFactory.createConfigService(properties);
        try {
            NamingService observer = NacosFactory.createNamingService(properties);
            try {
                assertTrue(config.publishConfig(dataId, group, KEY + "=first"));
                await().atMost(TIMEOUT).untilAsserted(() ->
                        assertEquals(KEY + "=first", config.getConfig(dataId, group, 2000)));

                /*
                 * 配置和服务分组故意不同，避免默认组碰巧命中。端口由嵌入式容器分配。
                 */
                try (var context = SpringApplication.run(Application.class,
                        "--server.address=127.0.0.1", "--server.port=0",
                        "--easy4j.server-name=" + service, "--easy4j.enable-sca=true",
                        "--easy4j.nacos-url=" + address, "--easy4j.nacos-namespace=public",
                        "--easy4j.nacos-config-enable=true", "--easy4j.nacos-discovery-enable=true",
                        "--easy4j.nacos-group=" + group, "--easy4j.nacos-discovery-group=" + registry,
                        "--easy4j.data-ids=" + dataId, "--easy4j.force-register-to-registry=true",
                        "--spring.cloud.nacos.discovery.ip=127.0.0.1", "--spring.cloud.client.ip-address=127.0.0.1",
                        "--spring.cloud.sentinel.enabled=false", "--easy4j.disabled.db.autoddl=true",
                        "--easy4j.seata-enable=false", "--seata.enabled=false",
                        "--easy4j.data-source-url=jdbc:h2:mem:orders_" + run + "@sa:",
                        "--logging.level.root=WARN")) {
                    var environment = context.getEnvironment();
                    int port = environment.getRequiredProperty("local.server.port", Integer.class);
                    var discovery = context.getBean(DiscoveryClient.class);
                    var invoker = context.getBean(NamingServerInvoker.class);
                    /*
                     * 按类型和仅按名称的查找必须复用同一客户端，不能创建第二个 Spring 容器外的调用器。
                     */
                    assertSame(invoker, ContextPlugins.call(null, Easy4jNacosInvokerApi.class));
                    assertSame(invoker, ContextPlugins.call("easy4jNacosInvokerApi", null));
                    var events = new LinkedBlockingQueue<String>();
                    var center = ConfigCenterFactory.get(environment);
                    assertEquals("first", environment.getProperty(KEY));
                    assertEquals("first", center.subscribe(KEY, (key, value, type) ->
                            events.offer(value == null ? "deleted" : value)));
                    await().atMost(TIMEOUT).untilAsserted(() -> {
                        assertTrue(observer.getAllInstances(service, registry, false).stream()
                                .anyMatch(instance -> instance.isHealthy() && instance.getPort() == port));
                        assertTrue(discovery.getInstances(service).stream()
                                .anyMatch(instance -> instance.getPort() == port));
                    });
                    assertTrue(observer.getAllInstances(service, group, false).isEmpty());
                    context.publishEvent(new NacosServicesRegisterEvent(this, alias, registry, port));
                    await().atMost(TIMEOUT).untilAsserted(() ->
                            assertTrue(observer.getAllInstances(alias, registry, false).stream()
                                    .anyMatch(instance -> instance.isHealthy() && instance.getPort() == port)));
                    assertTrue(invoker.get(service, null, "/orders/banner", Map.of(), null).contains("first"));

                    /*
                     * 不主动调用刷新器，只有真实推送生效后环境和控制器才会看到新配置。
                     */
                    assertTrue(config.publishConfig(dataId, group, KEY + "=second"));
                    await().atMost(TIMEOUT).untilAsserted(() -> {
                        assertEquals("second", environment.getProperty(KEY));
                        assertEquals("second", center.get(KEY));
                        assertTrue(events.contains("second"));
                    });
                    assertTrue(invoker.get(alias, registry, "/orders/banner", Map.of(), null).contains("second"));
                    assertTrue(config.removeConfig(dataId, group));
                    await().atMost(TIMEOUT).untilAsserted(() -> {
                        assertNull(environment.getProperty(KEY));
                        assertNull(center.get(KEY));
                        assertTrue(events.contains("deleted"));
                    });
                    assertTrue(invoker.get(service, null, "/orders/banner", Map.of(), null).contains("default"));
                    /*
                     * 两次配置刷新都不能重置已启动的连接池。实际借出 H2 连接，防止只验证配置键
                     * 就漏掉 Spring Cloud 属性重绑定对 Druid 驱动、URL 的破坏。
                     */
                    try (var connection = context.getBean(DataSource.class).getConnection()) {
                        assertTrue(connection.isValid(2));
                    }
                }
                /*
                 * 不结束 JVM，确保注销责任由当前应用承担。观察客户端每次主动查询服务端。
                 */
                await().atMost(TIMEOUT).untilAsserted(() -> {
                    assertTrue(observer.getAllInstances(service, registry, false).isEmpty());
                    assertTrue(observer.getAllInstances(alias, registry, false).isEmpty());
                });
            } finally {
                observer.shutDown();
            }
        } finally {
            try {
                config.removeConfig(dataId, group);
            } finally {
                config.shutDown();
            }
        }
    }

    /**
     * 仅使用注册中心时不提供配置地址或 Data ID。关闭主动注册后仍可消费已有服务，
     * 应用关闭后原调用器不允许创建新连接。
     *
     * @throws Exception 独立命名客户端创建或关闭失败
     */
    @Test
    void discoversWithoutSubscribingOrRegistering() throws Exception {
        String address = System.getenv("EASY4J_TEST_NACOS");
        String run = UUID.randomUUID().toString().replace("-", "");
        String service = "consumer-" + run;
        String registry = "REGISTRY_" + run;
        NamingService observer = NacosFactory.createNamingService(address);
        try {
            NamingServerInvoker invoker;
            try (var context = SpringApplication.run(Application.class,
                    "--server.address=127.0.0.1", "--server.port=0",
                    "--easy4j.server-name=" + service, "--easy4j.enable-sca=true",
                    "--easy4j.nacos-discovery-url=" + address,
                    "--easy4j.nacos-discovery-group=" + registry,
                    "--easy4j.nacos-config-enable=false", "--easy4j.nacos-discovery-enable=true",
                    "--spring.cloud.nacos.discovery.register-enabled=false",
                    "--spring.cloud.nacos.discovery.ip=127.0.0.1",
                    "--spring.cloud.sentinel.enabled=false", "--easy4j.disabled.db.autoddl=true",
                    "--easy4j.seata-enable=false", "--seata.enabled=false",
                    "--easy4j.data-source-url=jdbc:h2:mem:orders_" + run + "@sa:",
                    "--logging.level.root=WARN")) {
                invoker = context.getBean(NamingServerInvoker.class);
                assertEquals(registry, invoker.getGroup());
                assertEquals(address, invoker.getServerAddr());
                assertTrue(observer.getAllInstances(service, registry, false).isEmpty());
                /*
                 * 观察客户端模拟另一台服务，当前应用只发现和调用，不主动注册。
                 */
                int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
                String provider = "provider-" + run;
                observer.registerInstance(provider, registry, "127.0.0.1", port);
                try {
                    await().atMost(TIMEOUT).untilAsserted(() ->
                            assertTrue(invoker.getNamingService().selectInstances(provider, registry, true).stream()
                                    .anyMatch(instance -> instance.getPort() == port)));
                    assertTrue(invoker.get(provider, null, "/orders/banner", Map.of(), null).contains("default"));
                } finally {
                    observer.deregisterInstance(provider, registry, "127.0.0.1", port);
                }
            }
            assertThrows(IllegalStateException.class, invoker::getNamingService);
            assertNull(ContextPlugins.call("easy4jNacosInvokerApi", Easy4jNacosInvokerApi.class));
        } finally {
            observer.shutDown();
        }
    }

    /**
     * 测试应用通过正常 MVC 入口返回当前生效的业务配置。
     */
    @Easy4JStarter
    @RestController
    static class Application {
        private final Environment environment;

        /**
         * 保留当前应用的环境引用，供每次请求读取生效值。
         *
         * @param environment 当前服务进程的 Spring 环境
         */
        Application(Environment environment) {
            this.environment = environment;
        }

        /**
         * 按当前环境查询订单提示，远端配置被删除后提供本地缺省值。
         *
         * @return 订单提示
         */
        @GetMapping("/orders/banner")
        public EasyResult<String> banner() {
            return EasyResult.ok(environment.getProperty(KEY, "default"));
        }
    }
}
