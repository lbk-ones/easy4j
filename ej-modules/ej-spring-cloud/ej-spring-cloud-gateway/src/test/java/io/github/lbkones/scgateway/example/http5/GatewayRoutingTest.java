package io.github.lbkones.scgateway.example.http5;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.scgateway.Config;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionWriter;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.server.HttpServer;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 用真实网关和本机回环上游验证 WebFlux 路由、服务发现、Sentinel 规则与统一错误响应。
 * 只在随机端口监听，测试结束后恢复进程规则并关闭两个 HTTP 服务。
 */
class GatewayRoutingTest {

    /**
     * 通过服务名选择上游，检查转发路径及查询串。未找到实例时走统一异常处理，
     * 流控拒绝时不能再向上游发送请求，撤销规则后下一次请求应恢复成功。
     */
    @Test
    void routesThroughDiscoveryAndRejectsBlockedRequests() {
        var received = new AtomicInteger();
        var previous = GatewayRuleManager.getRules();
        var previousHandler = GatewayCallbackManager.getBlockHandler();
        var backend = HttpServer.create().host("127.0.0.1").port(0).handle((request, response) -> {
            received.incrementAndGet();
            return response.sendString(Mono.just("inventory:" + request.uri()));
        }).bindNow();
        try (var context = SpringApplication.run(Application.class,
                "--server.address=127.0.0.1", "--server.port=0",
                "--easy4j.server-name=inventory-gateway",
                "--easy4j.nacos-discovery-enable=false", "--easy4j.nacos-config-enable=false",
                "--spring.cloud.nacos.config.enabled=false", "--spring.cloud.nacos.discovery.enabled=false",
                "--spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                        + "com.alibaba.cloud.sentinel.gateway.scg.SentinelSCGAutoConfiguration",
                "--spring.main.web-application-type=reactive",
                "--spring.cloud.discovery.client.simple.instances.inventory[0].uri=http://127.0.0.1:" + backend.port(),
                "--spring.cloud.gateway.server.webflux.routes[0].id=orders",
                "--spring.cloud.gateway.server.webflux.routes[0].uri=lb://inventory",
                "--spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/orders/**",
                "--spring.cloud.gateway.server.webflux.routes[1].id=offline",
                "--spring.cloud.gateway.server.webflux.routes[1].uri=lb://missing-inventory",
                "--spring.cloud.gateway.server.webflux.routes[1].predicates[0]=Path=/offline/**",
                "--easy4j.sca-gateway-flow-qps=83",
                "--logging.level.root=WARN")) {
            var port = context.getEnvironment().getRequiredProperty("local.server.port");
            var client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                    .responseTimeout(Duration.ofSeconds(10)).build();
            assertThat(context.getBean(Config.class).getAllRouteIds()).contains("orders", "offline");
            assertThat(GatewayRuleManager.getRules()).anyMatch(rule ->
                    rule.getResource().equals("orders") && rule.getCount() == 83);
            client.get().uri("/orders/42?sku=3").exchange().expectStatus().isOk()
                    .expectBody(String.class).isEqualTo("inventory:/orders/42?sku=3");
            assertThat(received.get()).isEqualTo(1);
            client.get().uri("/offline/42").exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.code").isEqualTo(BusCode.A00061)
                    .jsonPath("$.message").isEqualTo("503 SERVICE_UNAVAILABLE");

            /*
             * 直接装载零配额规则，避免用大量并发请求和窗口边界猜测是否触发限流。
             */
            GatewayRuleManager.loadRules(Set.of(new GatewayFlowRule("orders").setCount(0)));
            /*
             * 运行中注册和移除路由，默认规则随之更新，不能覆盖已由业务接管的订单限额。
             */
            var writer = context.getBean(RouteDefinitionWriter.class);
            var extra = new RouteDefinition();
            extra.setId("extra");
            extra.setUri(URI.create("lb://inventory"));
            extra.setPredicates(List.of(new PredicateDefinition("Path=/extra/**")));
            writer.save(Mono.just(extra)).block(Duration.ofSeconds(5));
            context.publishEvent(new RefreshRoutesEvent(this));
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(GatewayRuleManager.getRulesForResource("extra")).anyMatch(rule -> rule.getCount() == 83));
            writer.delete(Mono.just("extra")).block(Duration.ofSeconds(5));
            context.publishEvent(new RefreshRoutesEvent(this));
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(GatewayRuleManager.getRulesForResource("extra")).isNullOrEmpty());
            assertThat(GatewayRuleManager.getRulesForResource("orders"))
                    .singleElement().satisfies(rule -> assertThat(rule.getCount()).isZero());
            client.get().uri("/orders/42").exchange()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                    .expectBody().jsonPath("$.code").isEqualTo(BusCode.A00025)
                    .jsonPath("$.data").isEqualTo("orders");
            assertThat(received.get()).isEqualTo(1);
            GatewayRuleManager.loadRules(Set.of());
            client.get().uri("/orders/43").exchange().expectStatus().isOk()
                    .expectBody(String.class).isEqualTo("inventory:/orders/43");
            assertThat(received.get()).isEqualTo(2);
        } finally {
            GatewayRuleManager.loadRules(previous);
            GatewayCallbackManager.setBlockHandler(previousHandler);
            backend.disposeNow();
        }
    }

    /**
     * 使用初始化器的普通 HTTP 代理模板。关停 Sentinel 时不注册网关过滤器，
     * 不修改进程级限额和阻断回调，代理仍然能够转发请求。
     */
    @Test
    void disablesSentinelForPlainHttpProxy() {
        var previous = GatewayRuleManager.getRules();
        var handler = GatewayCallbackManager.getBlockHandler();
        var backend = HttpServer.create().host("127.0.0.1").port(0).handle((request, response) ->
                response.sendString(Mono.just("plain:" + request.uri()))).bindNow();
        try (var context = SpringApplication.run(Application.class,
                "--server.address=127.0.0.1", "--server.port=0",
                "--easy4j.server-name=plain-gateway",
                "--easy4j.nacos-discovery-enable=false", "--easy4j.nacos-config-enable=false",
                "--spring.cloud.nacos.config.enabled=false", "--spring.cloud.nacos.discovery.enabled=false",
                "--spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                        + "com.alibaba.cloud.sentinel.gateway.scg.SentinelSCGAutoConfiguration",
                "--spring.main.web-application-type=reactive", "--spring.cloud.sentinel.enabled=false",
                "--spring.cloud.gateway.server.webflux.routes[0].id=backend",
                "--spring.cloud.gateway.server.webflux.routes[0].uri=http://127.0.0.1:" + backend.port(),
                "--spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/api/**",
                "--logging.level.root=WARN")) {
            var port = context.getEnvironment().getRequiredProperty("local.server.port");
            WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build()
                    .get().uri("/api/items").exchange().expectStatus().isOk()
                    .expectBody(String.class).isEqualTo("plain:/api/items");
            assertThat(context.containsBean("sentinelGatewayFilter")).isFalse();
            assertThat(context.containsBean("sentinelGatewayBlockExceptionHandler")).isFalse();
            assertThat(GatewayRuleManager.getRules()).isEqualTo(previous);
            assertThat(GatewayCallbackManager.getBlockHandler()).isSameAs(handler);
        } finally {
            GatewayRuleManager.loadRules(previous);
            GatewayCallbackManager.setBlockHandler(handler);
            backend.disposeNow();
        }
    }

    /**
     * 与网关初始化器使用相同的标准应用入口。
     */
    @Easy4JStarter
    static class Application {
    }
}
