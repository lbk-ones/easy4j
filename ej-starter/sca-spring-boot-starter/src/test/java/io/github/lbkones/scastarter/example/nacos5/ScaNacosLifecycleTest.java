package io.github.lbkones.scastarter.example.nacos5;

import com.alibaba.cloud.nacos.refresh.NacosConfigRefreshEvent;
import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.naming.NamingService;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.context.ContextPlugins;
import io.github.lbkones.context.api.sca.Easy4jNacosInvokerApi;
import io.github.lbkones.context.event.NacosServicesRegisterEvent;
import io.github.lbkones.configapi.ConfigCenterFactory;
import io.github.lbkones.scregistrynacos.NamingServerInvoker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.cloud.context.scope.refresh.RefreshScopeRefreshedEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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
    private static final String MAX_ACTIVE = "spring.datasource.druid.max-active";
    private static final String INITIALIZE_SCHEMA = "spring.quartz.jdbc.initialize-schema";
    private static final String REJECT_IN_PROCESSOR = "reject-in-processor";
    private static final String REJECT_IN_LISTENER = "reject-in-listener";
    private static final String REJECT_IN_SCOPE = "reject-in-scope";
    private static final String PROCESSOR_PROBE = "test.sca-nacos.processor-probe";

    /**
     * 先发布配置，启动后通过独立客户端和 Spring Cloud 检查实际注册。
     * 验证配置绑定、后续环境处理器、同步事件监听器和刷新作用域失败时均保留上一次有效值且不重试。
     * 混合推送及删除整份配置时，业务键正常通知，连接池和建表设置保留启动值且无订阅回调。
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
                String initial = KEY + "=first\n" + MAX_ACTIVE + "=200\n" + INITIALIZE_SCHEMA + "=never";
                assertTrue(config.publishConfig(dataId, group, initial));
                await().atMost(TIMEOUT).untilAsserted(() ->
                        assertEquals(initial, config.getConfig(dataId, group, 2000)));

                /*
                 * 在 SCA 转发前记录本次订阅的通知，刷新中止时也能观察到重复投递。
                 * 配置和服务分组故意不同，避免默认组碰巧命中。端口由嵌入式容器分配。
                 */
                var notifications = new LinkedBlockingQueue<NacosConfigRefreshEvent>();
                var application = new SpringApplication(Application.class);
                var previousValuesVisible = new AtomicBoolean();
                application.setDefaultProperties(Map.of(PROCESSOR_PROBE, previousValuesVisible));
                application.addListeners(event -> {
                    if (event instanceof NacosConfigRefreshEvent change
                            && group.equals(change.getGroup()) && dataId.equals(change.getDataId())) {
                        notifications.offer(change);
                    }
                });
                try (var context = application.run(
                        "--server.address=127.0.0.1", "--server.port=0",
                        "--easy4j.server-name=" + service, "--easy4j.enable-sca=true",
                        "--easy4j.nacos-url=" + address, "--easy4j.nacos-namespace=public",
                        "--easy4j.nacos-config-enable=true", "--easy4j.nacos-discovery-enable=true",
                        "--easy4j.nacos-group=" + group, "--easy4j.nacos-discovery-group=" + registry,
                        "--easy4j.data-ids=" + dataId, "--easy4j.force-register-to-registry=true",
                        "--spring.cloud.nacos.discovery.ip=127.0.0.1", "--spring.cloud.client.ip-address=127.0.0.1",
                        "--spring.cloud.sentinel.enabled=false", "--easy4j.disabled.db.autoddl=true",
                        "--spring.quartz.job-store-type=memory", "--spring.datasource.druid.min-idle=1",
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
                    var pool = context.getBean(DataSource.class).unwrap(DruidDataSource.class);
                    var protectedEvents = new LinkedBlockingQueue<String>();
                    assertEquals(Map.of(MAX_ACTIVE, "200", INITIALIZE_SCHEMA, "never"),
                            center.subscribe(List.of(MAX_ACTIVE, INITIALIZE_SCHEMA),
                                    (key, value, type) -> protectedEvents.offer(key)));
                    assertStartupValues(context, pool);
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
                     * 非法端口在绑定阶段失败，后续推送分别在环境链末尾、环境变更事件和作用域刷新事件中失败。
                     * 每次都跨过客户端的五秒监听检查周期，确认没有重复投递，也没有发出需要撤销的按键通知。
                     */
                    var listenerReached = new AtomicBoolean();
                    var scopeReached = new AtomicBoolean();
                    var scope = context.getBean(RefreshScope.class);
                    String probe = "orders.test-scope-" + run;
                    context.addApplicationListener(event -> {
                        if (event instanceof EnvironmentChangeEvent change && change.getKeys().contains(KEY)
                                && REJECT_IN_LISTENER.equals(environment.getProperty(KEY))) {
                            listenerReached.set(true);
                            throw new IllegalStateException("模拟同步配置变更通知失败");
                        }
                        if (event instanceof RefreshScopeRefreshedEvent
                                && REJECT_IN_SCOPE.equals(environment.getProperty(KEY))) {
                            /*
                             * 模拟同步监听器读取刷新作用域并随后失败，失败值不能缓存在新实例中。
                             */
                            Object value = scope.get(probe, () -> environment.getRequiredProperty(KEY));
                            scopeReached.set(REJECT_IN_SCOPE.equals(value));
                            throw new IllegalStateException("模拟刷新作用域通知失败");
                        }
                    });
                    for (String rejected : List.of("invalid\neasy4j.server-port=invalid",
                            REJECT_IN_PROCESSOR, REJECT_IN_LISTENER, REJECT_IN_SCOPE)) {
                        notifications.clear();
                        assertTrue(config.publishConfig(dataId, group, KEY + "=" + rejected + "\norders.failed=true"));
                        assertNotNull(notifications.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS));
                        assertNull(notifications.poll(6, TimeUnit.SECONDS), "同一份非法配置被再次投递");
                        assertEquals("first", environment.getProperty(KEY));
                        assertEquals("first", center.get(KEY));
                        assertNull(environment.getProperty("orders.failed"));
                        assertNull(center.get("orders.failed"));
                        assertTrue(events.isEmpty(), "失败配置触发了按键订阅");
                    }
                    assertTrue(previousValuesVisible.get(), "环境链末尾未观察到上一版有效值");
                    assertTrue(listenerReached.get(), "未执行同步配置变更监听器");
                    assertTrue(scopeReached.get(), "未执行刷新作用域监听器");
                    assertEquals("first", scope.get(probe, () -> environment.getRequiredProperty(KEY)));

                    /*
                     * 同一份推送同时修改业务键和启动设置。等待业务订阅收到更新后检查启动设置，
                     * 继续删除整份文档，确认连接池和建表配置不会随业务键一起被删除。
                     */
                    String mixed = KEY + "=second\n" + MAX_ACTIVE + "=300\n" + INITIALIZE_SCHEMA + "=embedded";
                    assertTrue(config.publishConfig(dataId, group, mixed));
                    await().atMost(TIMEOUT).untilAsserted(() -> {
                        assertEquals("second", environment.getProperty(KEY));
                        assertEquals("second", center.get(KEY));
                        assertTrue(events.contains("second"));
                    });
                    assertStartupValues(context, pool);
                    assertTrue(protectedEvents.isEmpty(), "混合推送触发了启动设置的订阅");
                    assertTrue(invoker.get(alias, registry, "/orders/banner", Map.of(), null).contains("second"));
                    assertTrue(config.removeConfig(dataId, group));
                    await().atMost(TIMEOUT).untilAsserted(() -> {
                        assertNull(environment.getProperty(KEY));
                        assertNull(center.get(KEY));
                        assertTrue(events.contains("deleted"));
                    });
                    assertStartupValues(context, pool);
                    assertNull(protectedEvents.poll(1, TimeUnit.SECONDS), "启动设置变更或删除触发了订阅");
                    assertEquals(List.of("second", "deleted"), List.copyOf(events));
                    assertTrue(invoker.get(service, null, "/orders/banner", Map.of(), null).contains("default"));
                    /*
                     * 配置刷新失败、恢复和删除都不能重置已启动的连接池。实际借出 H2 连接，防止只验证配置键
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
     * 在启动、混合推送和配置删除后核对运行环境、按键缓存及实际连接池。
     * 每次从当前上下文重新获取数据源，避免仅检查已被替换的旧实例。
     *
     * @param context 本轮真实 SCA 应用上下文
     * @param pool 应用启动时创建的主库连接池，由应用关闭时释放
     * @throws SQLException 当前数据源无法取得底层 Druid 连接池
     */
    private static void assertStartupValues(ConfigurableApplicationContext context, DruidDataSource pool)
            throws SQLException {
        var environment = context.getEnvironment();
        var center = ConfigCenterFactory.get(environment);
        assertEquals("200", environment.getProperty(MAX_ACTIVE));
        assertEquals("200", center.get(MAX_ACTIVE));
        assertEquals("never", environment.getProperty(INITIALIZE_SCHEMA));
        assertEquals("never", center.get(INITIALIZE_SCHEMA));
        assertSame(pool, context.getBean(DataSource.class).unwrap(DruidDataSource.class));
        assertEquals(200, pool.getMaxActive());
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
     * 仅在本例设置的刷新副本上模拟 Nacos 配置已解析但后续环境处理器失败的情况。
     * 标记随测试应用的默认属性传递，避免其他测试或并行容器共享状态。
     */
    @Order(Ordered.LOWEST_PRECEDENCE)
    public static final class LateRefreshFailure implements EnvironmentPostProcessor {

        /**
         * 在处理器抛错前检查正式环境和订阅缓存，防止提前写入再回滚掩盖了中间状态。
         *
         * @param environment 本轮启动环境或刷新副本
         * @param application 当前应用
         * @throws IllegalStateException 收到本例约定由后续处理器拒绝的值
         */
        @Override
        public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
            var probe = environment.getProperty(PROCESSOR_PROBE, AtomicBoolean.class);
            if (probe == null || !REJECT_IN_PROCESSOR.equals(environment.getProperty(KEY))) {
                return;
            }
            var owners = EnvironmentResource.refreshOwners(environment);
            probe.set(!owners.isEmpty() && owners.stream().allMatch(owner -> {
                var live = owner.getEnvironment();
                return "first".equals(live.getProperty(KEY)) && "first".equals(ConfigCenterFactory.get(live).get(KEY));
            }));
            throw new IllegalStateException("模拟环境链末尾失败");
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
