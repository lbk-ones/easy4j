package io.github.lbkones.scgateway.example.http5;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.exception.NacosException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.server.HttpServer;

import java.time.Duration;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 使用显式指定的本机测试注册中心验证动态路由。每次仅操作本次生成的随机服务名和分组，
 * 测试结束时注销上游，关闭注册客户端与两个 Web 服务，恢复共享规则。
 */
@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_NACOS", matches = "127[.]0[.]0[.]1:[0-9]+")
class NacosGatewayTest {
    /**
     * 网关按初始化器服务发现模板装配，通过注册中心发现实际上游，并在转发时移除服务名前缀。
     *
     * @throws NacosException 当前隔离注册中心不可用或服务注册、注销失败
     */
    @Test
    void discoversUpstreamAndRoutesWithoutStaticUri() throws NacosException {
        String address = System.getenv("EASY4J_TEST_NACOS");
        String suffix = UUID.randomUUID().toString();
        String group = "gateway-" + suffix;
        String service = "inventory-" + suffix;
        var config = new Properties();
        config.setProperty(PropertyKeyConst.SERVER_ADDR, address);
        config.setProperty(PropertyKeyConst.NAMESPACE, "public");
        var previous = GatewayRuleManager.getRules();
        var handler = GatewayCallbackManager.getBlockHandler();
        var naming = NacosFactory.createNamingService(config);
        try {
            var backend = HttpServer.create().host("127.0.0.1").port(0).handle((request, response) ->
                    response.sendString(Mono.just("nacos:" + request.uri()))).bindNow();
            try {
                naming.registerInstance(service, group, "127.0.0.1", backend.port());
                /*
                 * 仅通过 Nacos 发现实例，避免本地服务列表掩盖注册发现故障。
                 */
                try (var context = SpringApplication.run(GatewayRoutingTest.Application.class,
                        "--server.address=127.0.0.1", "--server.port=0",
                        "--easy4j.server-name=gateway-" + suffix,
                        "--easy4j.nacos-discovery-enable=true", "--easy4j.nacos-config-enable=false",
                        "--easy4j.enable-sca=true", "--easy4j.nacos-url=" + address,
                        "--easy4j.nacos-namespace=public", "--easy4j.nacos-group=" + group,
                        "--easy4j.data-ids=inventory.yaml",
                        "--spring.cloud.nacos.discovery.ip=127.0.0.1",
                        "--spring.cloud.nacos.discovery.register-enabled=false",
                        "--spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                                + "com.alibaba.cloud.sentinel.gateway.scg.SentinelSCGAutoConfiguration",
                        "--spring.main.web-application-type=reactive",
                        "--spring.cloud.gateway.server.webflux.discovery.locator.enabled=true",
                        "--logging.level.root=WARN")) {
                    var discovery = context.getBean(DiscoveryClient.class);
                    await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                            assertThat(discovery.getInstances(service)).anyMatch(i -> i.getPort() == backend.port()));
                    String port = context.getEnvironment().getRequiredProperty("local.server.port");
                    var client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                            .responseTimeout(Duration.ofSeconds(10)).build();
                    await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                            client.get().uri("/" + service + "/items/42").exchange().expectStatus().isOk()
                                    .expectBody(String.class).isEqualTo("nacos:/items/42"));
                    assertThat(GatewayRuleManager.getRules()).anyMatch(rule -> rule.getResource().contains(service));
                } finally {
                    naming.deregisterInstance(service, group, "127.0.0.1", backend.port());
                }
            } finally {
                backend.disposeNow();
            }
        } finally {
            GatewayRuleManager.loadRules(previous);
            GatewayCallbackManager.setBlockHandler(handler);
            naming.shutDown();
        }
    }
}
