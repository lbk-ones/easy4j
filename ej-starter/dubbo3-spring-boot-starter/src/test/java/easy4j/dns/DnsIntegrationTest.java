package easy4j.dns;

import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import easy4j.dns.consumer.ConsumerApplication;
import easy4j.dns.provider.ProviderApplication;
import io.github.lbkones.pure.collection.ListTs;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 在独立 JVM 中运行提供者，本进程运行消费者，使用显式指定的本地测试 Nacos。
 * 每次使用独立分组，退出时删除测试配置、恢复限流规则并关闭两个容器。
 */
@EnabledIfSystemProperty(named = "dns.nacos", matches = "127[.]0[.]0[.]1:[0-9]+")
class DnsIntegrationTest {

    /**
     * 覆盖配置读取、服务发现、实际调用、配置推送与回退、业务异常、限流及解除限流。
     *
     * @param temporary JUnit 提供的临时目录，用于存放子进程的长类路径
     * @throws Exception Nacos 读写、进程控制或应用启动失败
     */
    @Test
    void discoverAndInvoke(@TempDir Path temporary) throws Exception {
        String address = System.getProperty("dns.nacos");
        String group = "DNS_" + UUID.randomUUID().toString().replace("-", "");
        String app = "provider.properties";
        String common = "common.yaml";
        var config = NacosFactory.createConfigService(address);
        try {
            assertTrue(config.publishConfig(common, group, "easy4j.disabled.db.autoddl: true\nprobe:\n  message: shared"));
            assertTrue(config.publishConfig(app, group, "probe.message=initial"));
            Path classpath = temporary.resolve("classpath.txt");
            String paths = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
            Files.writeString(classpath, "-classpath \"" + paths.replace('\\', '/') + "\"");
            List<String> command = ListTs.mutableListOf(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "@" + classpath, ProviderApplication.class.getName());
            /*
             * 同一组连接使用两种真实的 Spring Boot 配置文件，避免命令行参数
             * 意外覆盖文件中有问题的键名、简写或 YAML 列表。
             */
            Path providerConfig = temporary.resolve("bootstrap.yaml");
            Files.writeString(providerConfig, """
                    easy4j:
                      server-name: dns-provider
                      nacos-url: "%s"
                      nacos-group: %s
                      data-ids:
                        - provider.properties
                        - common.yaml
                      nacos-config-strict: true
                    """.formatted(address, group));
            Path consumerConfig = temporary.resolve("consumer.properties");
            Files.writeString(consumerConfig, """
                    easy4j.server-name=dns-consumer
                    easy4j.disabled.db.autoddl=true
                    easy4j.nacos-discovery-url=%s
                    easy4j.nacos-discovery-group=%s
                    """.formatted(address, group));
            /*
             * 只指定目录，要求提供者自己识别 bootstrap.yaml。
             * 该文件只提供注册和配置入口，禁用系统表的开关来自公共 Data ID。
             */
            command.addAll(arguments(temporary));
            Path ready = temporary.resolve("ready");
            command.add("--probe.ready=" + ready);

            Path log = Path.of("target", "dns-provider.log");
            Process provider = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile())
                    .start();
            try {
                await().atMost(Duration.ofSeconds(60))
                        .failFast("提供者退出，请检查 " + log, () -> !provider.isAlive())
                        .until(() -> Files.exists(ready));
                checkRegistration(address, group, true);
                verifyCalls(consumerConfig, config, app, common, group);
            } finally {
                provider.getOutputStream().close();
                if (!provider.waitFor(20, TimeUnit.SECONDS)) {
                    provider.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                }
            }
            assertEquals(0, provider.exitValue(), "提供者未正常退出，请检查 " + log);
            checkRegistration(address, group, false);
        } finally {
            try {
                config.removeConfig(app, group);
                config.removeConfig(common, group);
            } finally {
                config.shutDown();
            }
        }
    }

    /**
     * 直接向 Nacos 查询服务实例，不使用 Dubbo 代理或订阅缓存推断上下线。
     *
     * @param address 本地测试注册中心地址
     * @param group 当前测试的隔离分组
     * @param expectedOnline 是否预期存在提供者
     * @throws Exception 无法创建或释放查询客户端
     */
    private void checkRegistration(String address, String group, boolean expectedOnline) throws Exception {
        var naming = NacosFactory.createNamingService(address);
        try {
            await().atMost(Duration.ofSeconds(10))
                    .until(() -> naming.getAllInstances("dns-provider", group, false).isEmpty() != expectedOnline);
        } finally {
            naming.shutDown();
        }
    }

    /**
     * 在提供端就绪后启动真实消费者，使用测试客户端模拟运行中的配置发布。
     *
     * @param consumerConfig 消费端配置文件
     * @param config 测试配置客户端
     * @param app 提供端的应用 Data ID
     * @param common 公共 YAML 配置的 Data ID
     * @param group 隔离本次测试的分组
     * @throws Exception 应用启动、调用或配置推送失败
     */
    private void verifyCalls(Path consumerConfig, ConfigService config,
                             String app, String common, String group) throws Exception {
        try (var consumer = SpringApplication.run(ConsumerApplication.class,
                arguments(consumerConfig).toArray(String[]::new))) {
            assertEquals("dns-consumer", consumer.getEnvironment().getProperty("dubbo.application.name"));
            ProviderApplication.verifyDatabase(consumer);
            EchoService proxy = consumer.getBean(ConsumerApplication.class).echoService;
            assertEquals("initial", proxy.echo());
            /*
             * 在同一条 RPC 引用上分别观察覆盖、删除回退、公共文件更新与应用重新发布。
             */
            assertTrue(config.publishConfig(app, group, "probe.message=changed"));
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertEquals("changed", proxy.echo()));
            assertTrue(config.removeConfig(app, group));
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertEquals("shared", proxy.echo()));
            assertTrue(config.publishConfig(common, group,
                    "easy4j.disabled.db.autoddl: true\nprobe:\n  message: 公共配置更新"));
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertEquals("公共配置更新", proxy.echo()));
            assertTrue(config.publishConfig(app, group, "probe.message=updated"));
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertEquals("updated", proxy.echo()));
            RpcException failure = assertThrows(RpcException.class, proxy::fail);
            assertTrue(failure.isBiz(), failure::toString);
            assertTrue(failure.getMessage().contains("dns-probe-failed"));

            /*
             * 对无参方法设置零 QPS，保证本次调用由 Sentinel 真实过滤器拒绝。
             */
            var previous = FlowRuleManager.getRules();
            try {
                FlowRule rule = new FlowRule(EchoService.class.getName() + ":echo()");
                rule.setCount(0);
                FlowRuleManager.loadRules(List.of(rule));
                RuntimeException blocked = assertThrows(RuntimeException.class, proxy::echo);
                assertTrue(BlockException.isBlockException(blocked), blocked.toString());
            } finally {
                FlowRuleManager.loadRules(previous);
            }
            assertEquals("updated", proxy.echo());
        }
    }

    /**
     * 为两端提供相同的隔离分组和不同的服务名称。端口由运行环境分配，
     * 数据源只使用进程内 H2，避免连接已有数据库。
     *
     * @param config 提供端的配置目录或消费端的独立配置文件
     * @return 可直接传递给 Spring Boot 的启动参数
     */
    private List<String> arguments(Path config) {
        return List.of(
                "--spring.config.location=" + config.toUri(),
                "--server.port=0",
                "--easy4j.data-source-url=jdbc:h2:mem:dns;QUERY_STATISTICS=TRUE@sa:",
                "--dubbo.protocol.port=-1",
                "--dubbo.application.qos-enable=false",
                "--logging.level.root=WARN");
    }
}
