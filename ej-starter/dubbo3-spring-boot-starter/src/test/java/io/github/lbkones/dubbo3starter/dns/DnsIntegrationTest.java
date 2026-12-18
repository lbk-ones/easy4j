package io.github.lbkones.dubbo3starter.dns;

import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import io.github.lbkones.dubbo3starter.dns.consumer.ConsumerApplication;
import io.github.lbkones.dubbo3starter.dns.provider.ProviderApplication;
import io.github.lbkones.pure.collection.ListTs;
import org.apache.dubbo.rpc.RpcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootVersion;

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
 * 可传入另一版本的测试类路径，验证 Dubbo 发现调用和 Easy4j RPC 的两种网络协议。
 * 每次使用独立分组，退出时删除测试配置、恢复限流规则并关闭两个容器。
 */
@EnabledIfSystemProperty(named = "dns.nacos", matches = "127[.]0[.]0[.]1:[0-9]+")
class DnsIntegrationTest {

    /**
     * 覆盖配置读取、服务发现、实际调用、版本校验、配置推送与回退、业务异常、限流及解除限流。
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
            /*
             * 每个进程仅使用自己的依赖，避免在同一 JVM 内混用两代 Spring 类。
             * 传入的文件仅包含另一构建的 surefire.test.class.path，调用方负责选择受信任的构建。
             */
            String external = System.getProperty("dns.provider.classpath");
            String paths = external == null
                    ? System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"))
                    : Files.readString(Path.of(external)).trim();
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
            command.add("--easy4j.rpc.server.port=0");
            command.add("--easy4j.rpc.server.bind-address=127.0.0.1");
            command.add("--easy4j.rpc.server.protocols=easy4j,http");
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
                int port = Integer.parseInt(Files.readString(ready));
                assertTrue(port > 0);
                verifyCalls(consumerConfig, config, app, common, group, port);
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
     * @param port 提供进程在回环地址上为 Easy4j RPC 绑定的端口
     * @throws Exception 应用启动、调用或配置推送失败
     */
    private void verifyCalls(Path consumerConfig, ConfigService config,
                             String app, String common, String group, int port) throws Exception {
        var settings = ListTs.newArrayList(arguments(consumerConfig));
        settings.add("--easy4j.rpc.server.disabled=true");
        settings.add("--easy4j.rpc.client.host=127.0.0.1");
        settings.add("--easy4j.rpc.client.port=" + port);
        try (var consumer = SpringApplication.run(ConsumerApplication.class, settings.toArray(String[]::new))) {
            assertEquals("dns-consumer", consumer.getEnvironment().getProperty("dubbo.application.name"));
            ProviderApplication.verifyDatabase(consumer);
            var clients = consumer.getBean(ConsumerApplication.class);
            EchoService proxy = clients.echoService;
            String expected = System.getProperty("dns.provider.boot", SpringBootVersion.getVersion());
            /*
             * 同一份参数分别走 Dubbo、二进制 Kryo、二进制 Jackson 和 HTTP。
             * 期望值来自指定的提供端版本，禁止本进程的代理冒充另一版本的提供方。
             */
            for (var client : List.of(proxy, clients.binary, clients.json, clients.http)) {
                assertEquals(expected + "/兼容/9007199254740993", client.runtime("兼容", 9007199254740993L));
            }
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
            /*
             * 每种 RPC 连接收到远端异常后还应能继续发送正常请求，且不能因调用失败丢失配置更新。
             */
            for (var client : List.of(clients.binary, clients.json, clients.http)) {
                var error = assertThrows(io.github.lbkones.rpc.exception.RpcException.class, client::fail);
                assertTrue(error.getMessage().contains("dns-probe-failed"), error::toString);
                assertEquals("updated", client.echo());
            }
        }
    }

    /**
     * 为两端提供相同的隔离分组和不同的服务名称。Dubbo 使用 Nacos，Easy4j RPC 使用直连。
     * 端口由运行环境分配，
     * 数据源只使用进程内 H2，避免连接已有数据库。
     *
     * @param config 提供端的配置目录或消费端的独立配置文件
     * @return 可直接传递给 Spring Boot 的启动参数
     */
    private List<String> arguments(Path config) {
        return List.of(
                "--spring.config.location=" + config.toUri(),
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--easy4j.rpc.register-type=none",
                "--easy4j.data-source-url=jdbc:h2:mem:dns;QUERY_STATISTICS=TRUE@sa:",
                "--dubbo.protocol.port=-1",
                "--dubbo.application.qos-enable=false",
                "--logging.level.root=WARN");
    }
}
