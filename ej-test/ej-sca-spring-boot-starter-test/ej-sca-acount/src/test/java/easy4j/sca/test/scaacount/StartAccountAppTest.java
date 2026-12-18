package easy4j.sca.test.scaacount;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 按真实入口启动账户服务，使用随机回环端口和独立 H2，禁用外部注册和远端配置。
 * 每次验证结束后关闭应用上下文，释放连接池和嵌入式容器。
 */
class StartAccountAppTest {

    /**
     * 通过真实 HTTP 访问 Thymeleaf 视图，校验模板已进入运行时类路径。
     *
     * @throws Exception 连接本机服务或读取模板失败
     */
    @Test
    void rendersAccountPage() throws Exception {
        /*
         * 直接调用 main 保留启动注解，命令行参数覆盖账户服务主配置中的外部地址。
         */
        try (var context = SpringApplication.from(StartAccountApp::main).run(
                "--server.address=127.0.0.1", "--server.port=0",
                "--easy4j.nacos-url=127.0.0.1:1",
                "--easy4j.nacos-config-enable=false", "--easy4j.nacos-discovery-enable=false",
                "--spring.cloud.sentinel.enabled=false", "--easy4j.disabled.db.autoddl=true",
                "--easy4j.data-source-url=jdbc:h2:mem:sca_account@sa:", "--logging.level.root=WARN")
                .getApplicationContext()) {
            String port = context.getEnvironment().getRequiredProperty("local.server.port");
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/index2"))
                    .timeout(Duration.ofSeconds(10))
                    .build();
            var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertTrue(response.body().contains("<title>用户登录</title>"));
        }
    }
}
