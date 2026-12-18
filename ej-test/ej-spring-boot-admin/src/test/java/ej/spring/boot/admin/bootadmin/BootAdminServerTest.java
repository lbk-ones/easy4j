package ej.spring.boot.admin.bootadmin;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过随机回环端口验证监控端的 HTTP 认证边界，结束时关闭独立的应用上下文。
 */
class BootAdminServerTest {

    /**
     * 认证前可浏览登录页，认证后可以读取实例列表。每次启动使用独立测试凭据。
     *
     * @throws Exception 服务无法启动或本地请求失败
     */
    @Test
    void requiresAuthenticationForInstances() throws Exception {
        String password = UUID.randomUUID().toString();
        try (var context = SpringApplication.from(BootAdminServer::main).run(
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.boot.admin.client.enabled=false", "--spring.boot.admin.context-path=/monitor",
                "--spring.security.user.name=viewer", "--spring.security.user.password=" + password,
                "--logging.level.root=WARN").getApplicationContext()) {
            String port = context.getEnvironment().getRequiredProperty("local.server.port");
            String base = "http://127.0.0.1:" + port + "/monitor";
            HttpClient client = HttpClient.newHttpClient();
            var login = HttpRequest.newBuilder(URI.create(base + "/login"))
                    .timeout(Duration.ofSeconds(10))
                    .build();
            assertEquals(200, client.send(login, HttpResponse.BodyHandlers.discarding()).statusCode());

            /*
             * 请求 JSON，避免浏览器登录页重定向掩盖未认证的实例读取。对同一路径再发
             * Basic 请求，以验证监控端使用了正确的上下文前缀和 Spring Security 过滤器。
             */
            var instances = HttpRequest.newBuilder(URI.create(base + "/instances"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json");
            assertEquals(401, client.send(instances.build(), HttpResponse.BodyHandlers.discarding()).statusCode());
            String auth = Base64.getEncoder().encodeToString(("viewer:" + password).getBytes(StandardCharsets.UTF_8));
            var authenticated = instances.header("Authorization", "Basic " + auth).build();
            var response = client.send(authenticated, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertTrue(response.body().strip().startsWith("["));
        }
    }
}
