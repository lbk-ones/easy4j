package io.github.lbkones.scopenfeign.example.http5;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.sun.net.httpserver.HttpServer;
import io.github.lbkones.base.starter.Easy4JStarterNd;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.core.BusCode;
import feign.Client;
import feign.Request;
import feign.RequestTemplate;
import io.github.lbkones.scopenfeign.EnableEasy4jOpenFeign;
import io.github.lbkones.scopenfeign.broadcast.BroadcastFeign;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.system.SysConstant;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.FeignClientFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用真实应用、回环上游和本地服务列表验证 Feign 代理、服务名路由与 Sentinel。
 * 进程规则由各用例恢复，测试类结束时统一关闭两个服务与工作池。
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FeignSentinelTest {
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicBoolean rejectNext = new AtomicBoolean();
    private final AtomicReference<String> tenant = new AtomicReference<>();
    private final AtomicReference<String> payload = new AtomicReference<>();
    private final ExecutorService workers = Easy4jThreads.newFixedThreadPool(2, "inventory-server");
    private ConfigurableApplicationContext application;
    private HttpServer server;

    /**
     * 在随机端口启动可控的库存服务。正常返回库存数量，故障时返回 HTTP 503。
     *
     * @throws IOException 本地 HTTP 端口绑定失败
     */
    @BeforeAll
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(workers);
        server.createContext("/inventory", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                tenant.set(exchange.getRequestHeaders().getFirst(SysConstant.X_TENANT_ID));
                payload.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] body = "12".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(rejectNext.getAndSet(false) ? 409 : status.get(), body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
        application = SpringApplication.run(Application.class,
                "--easy4j.server-name=orders", "--server.address=127.0.0.1", "--server.port=0",
                "--spring.cloud.discovery.client.simple.instances.inventory[0].uri=" + endpoint,
                "--spring.cloud.discovery.client.simple.instances.replicas[0].uri=" + endpoint,
                "--spring.cloud.discovery.client.simple.instances.replicas[1].uri=" + endpoint,
                "--spring.cloud.openfeign.httpclient.max-connections-per-route=1",
                "--spring.cloud.openfeign.httpclient.hc5.connection-request-timeout=2",
                "--spring.cloud.openfeign.httpclient.hc5.connection-request-timeout-unit=seconds",
                "--logging.level.root=WARN");
    }

    /**
     * 先停止发起请求的 Spring 应用，再关闭上游和池。
     */
    @AfterAll
    void stop() {
        try {
            if (application != null) {
                application.close();
            }
        } finally {
            if (server != null) {
                server.stop(0);
            }
            workers.shutdownNow();
        }
    }

    /**
     * 验证按服务名调用、线程租户透传、下游失败时执行业务降级以及恢复后的真实调用。
     */
    @Test
    void resolvesInventoryAndFallsBackOnServiceUnavailable() {
        var client = application.getBean(Inventory.class);
        var context = Easy4j.getContext();
        try {
            context.registerThreadHash(SysConstant.X_TENANT_ID, SysConstant.X_TENANT_ID, "tenant-5");
            int before = calls.get();
            assertThat(client.quantity()).isEqualTo(12);
            assertThat(tenant.get()).isEqualTo("tenant-5");
            status.set(503);
            assertThat(client.quantity()).isEqualTo(-1);
            /*
             * HC5 可能对幂等 GET 的 503 自动重试。必须实际到达下游，但不固定底层重试次数。
             */
            assertThat(calls.get()).isGreaterThanOrEqualTo(before + 2);
        } finally {
            context.clearHash();
            status.set(200);
        }
        assertThat(client.quantity()).isEqualTo(12);
        assertThat(tenant.get()).isNull();
    }

    /**
     * 两条注册记录指向同一上游，并且该路由只有一个连接名额。
     * 若广播等所有实例返回后才释放第一个响应，第二个调用将无法抵达服务端。
     */
    @Test
    void broadcastsToEveryReplicaAndReleasesTheOnlyConnection() {
        var replicas = application.getBean(Replicas.class);
        var manager = (PoolingHttpClientConnectionManager) application.getBean(HttpClientConnectionManager.class);
        assertThat(manager.getDefaultMaxPerRoute()).isEqualTo(1);
        int before = calls.get();
        for (int i = 0; i < 3; i++) {
            assertThat(replicas.quantity()).isEqualTo(12);
            assertThat(manager.getTotalStats().getLeased()).isZero();
        }
        assertThat(calls.get() - before).isEqualTo(6);
        /*
         * 一个实例拒绝后，其连接仍可用于下一个实例。后续成功结果应正常解码。
         */
        rejectNext.set(true);
        try {
            assertThat(replicas.quantity()).isEqualTo(12);
            assertThat(calls.get() - before).isEqualTo(8);
            assertThat(manager.getTotalStats().getLeased()).isZero();
        } finally {
            rejectNext.set(false);
        }
    }

    /**
     * 验证无实例和全部拒绝时返回可供 Feign 错误解码器使用的失败响应，
     * 原始请求须保留服务名，不能泄漏某一台副本的具体地址。
     *
     * @throws IOException 调用真实 Feign 子容器中的客户端失败
     */
    @Test
    void returnsAnErrorWithTheOriginalRequestForUnavailableReplicas() throws IOException {
        var client = application.getBean(FeignClientFactory.class).getInstance("replicas", Client.class);
        int before = calls.get();
        status.set(400);
        try {
            for (String service : List.of("absent", "replicas")) {
                var original = Request.create(Request.HttpMethod.GET, "http://" + service + "/inventory",
                        Map.of(), null, StandardCharsets.UTF_8, new RequestTemplate());
                try (var response = client.execute(original, new Request.Options())) {
                    assertThat(response.status()).isEqualTo(500);
                    assertThat(response.request()).isSameAs(original);
                }
            }
            assertThat(calls.get() - before).isEqualTo(2);
        } finally {
            status.set(200);
        }
    }

    /**
     * 通过真实 HC5 连接验证 RestClient 的 Jackson 3 长整数和本地时间格式。
     */
    @Test
    void preservesRestClientPayload() {
        String uri = "http://127.0.0.1:" + server.getAddress().getPort() + "/inventory";
        var body = Map.of("id", 9007199254740993L, "day", LocalDateTime.of(2024, 2, 29, 12, 0));
        Integer result = application.getBean(RestClient.class).post().uri(uri)
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(Integer.class);
        assertThat(result).isEqualTo(12);
        assertThat(payload.get()).contains("\"id\":\"9007199254740993\"", "\"day\":\"2024-02-29 12:00:00\"");
    }

    /**
     * 分别从服务方法和 MVC 两个入口触发拒绝，清除规则后同一请求应恢复。
     */
    @Test
    void enforcesResourceAndMvcRules() {
        var previous = FlowRuleManager.getRules();
        var port = application.getEnvironment().getRequiredProperty("local.server.port");
        var http = RestClient.create("http://127.0.0.1:" + port);
        try {
            assertThat(http.get().uri("/orders").retrieve().body(String.class)).isEqualTo("available");
            /*
             * 使用零配额让每次调用稳定触发限流，分别验证注解保护和公共 Web 异常处理。
             */
            FlowRuleManager.loadRules(List.of(new FlowRule("orderStatus").setCount(0)));
            assertThat(http.get().uri("/orders").retrieve().body(String.class)).isEqualTo("limited");
            FlowRuleManager.loadRules(List.of(new FlowRule("/orders").setCount(0)));
            var limited = http.get().uri("/orders").retrieve().toEntity(String.class);
            assertThat(limited.getStatusCode()).isEqualTo(HttpStatusCode.valueOf(200));
            assertThat(limited.getBody()).contains(BusCode.A00022);
            FlowRuleManager.loadRules(List.of());
            assertThat(http.get().uri("/orders").retrieve().body(String.class)).isEqualTo("available");
        } finally {
            FlowRuleManager.loadRules(previous);
        }
    }

    /**
     * 无数据库的标准应用入口，保留 Feign 和 Sentinel 的默认开关。
     */
    @Easy4JStarterNd
    @EnableEasy4jOpenFeign
    @Import({Orders.class, InventoryFallback.class})
    static class Application {
    }

    /**
     * 只声明服务名，固定地址由本地注册表按测试端口提供。
     */
    @FeignClient(name = "inventory", fallback = InventoryFallback.class)
    interface Inventory {
        /**
         * 查询库存。
         *
         * @return 正常库存数或降级值
         */
        @GetMapping("/inventory")
        int quantity();
    }

    /**
     * 单独使用广播配置，检查它只作用在指定的 Feign 子容器内。
     */
    @FeignClient(name = "replicas", configuration = BroadcastFeign.class)
    interface Replicas {
        /**
         * 查询每个副本，只解码一个成功响应。
         *
         * @return 任一副本返回的库存数量
         */
        @GetMapping("/inventory")
        int quantity();
    }

    /**
     * 用与正常库存不同的值标志降级成功。
     */
    @Component
    static class InventoryFallback implements Inventory {
        /**
         * 上游不可用时返回业务约定值。
         *
         * @return 负一表示库存暂时未知
         */
        @Override
        public int quantity() {
            return -1;
        }
    }

    /**
     * 通过 HTTP 验证框架自动注册的资源保护切面和 MVC 拦截器。
     */
    @RestController
    static class Orders {
        /**
         * 返回正常订单状态。
         *
         * @return 可用标识
         */
        @GetMapping("/orders")
        @SentinelResource(value = "orderStatus", blockHandler = "limited")
        public String orderStatus() {
            return "available";
        }

        /**
         * 在注解级规则拦截请求时返回约定状态。
         *
         * @param failure 触发本次限流的异常
         * @return 资源限流标识
         */
        public String limited(BlockException failure) {
            return "limited";
        }
    }
}
