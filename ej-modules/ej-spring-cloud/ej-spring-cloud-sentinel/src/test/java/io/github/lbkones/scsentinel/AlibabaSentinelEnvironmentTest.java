package io.github.lbkones.scsentinel;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Sentinel 的自动订阅按本次环境生成。测试只生成属性，不建立注册中心和控制台连接。
 */
class AlibabaSentinelEnvironmentTest {

    /**
     * 未开启认证的配置中心也要得到完整的两组规则，且缺省的控制台不能联网。
     */
    @Test
    void subscribesBothRulesWithoutAuthentication() {
        var env = new MockEnvironment()
                .withProperty("easy4j.nacos-url", "127.0.0.1:8848")
                .withProperty("easy4j.data-ids", "inventory.yaml")
                .withProperty("easy4j.nacos-group", "inventory");
        var sentinel = new AlibabaSentinelEnvironment();
        sentinel.initEnv(env, new SpringApplication());
        var properties = sentinel.getProperties();
        assertThat(properties).doesNotContainKey("spring.cloud.sentinel.transport.port");
        for (String type : List.of("flow", "degrade")) {
            String prefix = "spring.cloud.sentinel.datasource." + type + "-rule.nacos.";
            assertThat(properties)
                    .containsEntry(prefix + "server-addr", "127.0.0.1:8848")
                    .containsEntry(prefix + "groupId", "inventory")
                    .containsEntry(prefix + "dataId", "sentinel-" + type + "-rules")
                    .containsEntry(prefix + "rule-type", type)
                    .doesNotContainKeys(prefix + "username", prefix + "password");
        }
    }

    /**
     * 配置中心的 Easy4j 或原生开关关闭后，仅保留服务发现地址不能触发规则订阅。
     * 运行端口仍从本次绑定的配置读取。
     */
    @Test
    void respectsDisabledConfigAndCurrentDashboardSettings() {
        for (String key : List.of("easy4j.nacos-config-enable", "spring.cloud.nacos.config.enabled")) {
            var env = new MockEnvironment()
                    .withProperty(key, "false")
                    .withProperty("easy4j.nacos-url", "127.0.0.1:8848")
                    .withProperty("easy4j.data-ids", "inventory.yaml")
                    .withProperty("easy4j.sentinel-dashboard-enable", "true")
                    .withProperty("easy4j.sentinel-dashboard-url", "127.0.0.1:8080")
                    .withProperty("easy4j.sentinel-runtime-port", "8888");
            var sentinel = new AlibabaSentinelEnvironment();
            sentinel.initEnv(env, new SpringApplication());
            var properties = sentinel.getProperties();
            assertThat(properties)
                    .containsEntry("spring.cloud.sentinel.transport.dashboard", "127.0.0.1:8080")
                    .containsEntry("spring.cloud.sentinel.transport.port", "8888");
            assertThat(properties.stringPropertyNames()).noneMatch(name -> name.startsWith("spring.cloud.sentinel.datasource."));
        }
    }
}
