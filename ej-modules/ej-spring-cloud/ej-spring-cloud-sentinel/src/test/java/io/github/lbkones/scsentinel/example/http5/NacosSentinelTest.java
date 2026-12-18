package io.github.lbkones.scsentinel.example.http5;

import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.exception.NacosException;
import io.github.lbkones.base.starter.Easy4JStarterNd;
import io.github.lbkones.pure.core.BusCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 在隔离的本机 Nacos 分组中推送规则，验证 Sentinel 订阅能实际改变服务端的请求处理。
 * 测试关闭应用后移除规则文档并释放配置客户端。
 */
@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_NACOS", matches = "127[.]0[.]0[.]1:[0-9]+")
class NacosSentinelTest {
    private static final String DATA_ID = "sentinel-flow-rules";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    /**
     * 向运行中的应用发布零配额，再清空规则，依次断言成功、拒绝与恢复。
     *
     * @throws NacosException 测试配置中心连接、推送或关闭失败
     */
    @Test
    void blocksAndRecoversAfterRulePush() throws NacosException {
        String address = System.getenv("EASY4J_TEST_NACOS");
        String group = "sentinel-" + UUID.randomUUID();
        var options = new Properties();
        options.setProperty(PropertyKeyConst.SERVER_ADDR, address);
        options.setProperty(PropertyKeyConst.NAMESPACE, "public");
        var previous = FlowRuleManager.getRules();
        var config = NacosFactory.createConfigService(options);
        try {
            assertThat(config.publishConfig(DATA_ID, group, "[]")).isTrue();
            try (var application = SpringApplication.run(Application.class,
                    "--easy4j.server-name=inventory", "--server.address=127.0.0.1", "--server.port=0",
                    "--easy4j.nacos-url=" + address, "--easy4j.nacos-namespace=public",
                    "--easy4j.nacos-group=" + group, "--easy4j.nacos-config-enable=true",
                    "--easy4j.data-ids=inventory.yaml", "--logging.level.root=WARN")) {
                String port = application.getEnvironment().getRequiredProperty("local.server.port");
                var client = RestClient.create("http://127.0.0.1:" + port);
                assertThat(client.get().uri("/stock").retrieve().body(String.class)).isEqualTo("ready");
                /*
                 * 只经配置中心发布，不向本地规则管理器写入测试配额。
                 */
                String block = "[{\"resource\":\"/stock\",\"grade\":1,\"count\":0}]";
                assertThat(config.publishConfig(DATA_ID, group, block)).isTrue();
                await().atMost(TIMEOUT).untilAsserted(() ->
                        assertThat(client.get().uri("/stock").retrieve().body(String.class)).contains(BusCode.A00022));
                assertThat(config.publishConfig(DATA_ID, group, "[]")).isTrue();
                await().atMost(TIMEOUT).untilAsserted(() ->
                        assertThat(client.get().uri("/stock").retrieve().body(String.class)).isEqualTo("ready"));
            }
        } finally {
            try {
                config.removeConfig(DATA_ID, group);
            } finally {
                FlowRuleManager.loadRules(previous);
                config.shutDown();
            }
        }
    }

    /**
     * 使用无数据源的标准入口，避免数据库依赖影响限流测试。
     */
    @Easy4JStarterNd
    @Import(Stock.class)
    static class Application {
    }

    /**
     * HTTP 库存查询入口，拦截器放行后才返回正常结果。
     */
    @RestController
    static class Stock {
        /**
         * 返回用于识别成功请求的固定值。
         *
         * @return 库存服务的就绪标识
         */
        @GetMapping("/stock")
        public String status() {
            return "ready";
        }
    }
}
