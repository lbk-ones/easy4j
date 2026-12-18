package io.github.lbkones.initializrstarter;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用本机随机端口启动真实 Servlet 容器，验证独立启动和内嵌认证两个入口。
 * 测试直接调用页面使用的相对地址，结束时关闭应用。
 */
class InitializrApplicationTest {
    private static final String PROJECT = """
            {"starter":"ej-spring-nd-boot-starter","template":"api","group":"com.example",
             "artifact":"sample","version":"1.0","packageName":"com.example.sample",
             "format":"properties","port":8080,"features":["crud"],"modules":[]}
            """;

    /**
     * 受保护的入口必须出现在控制台工具清单，且不能通过独立入口绕开认证。
     * 未开启控制台时，独立入口无需提供凭据。
     *
     * @param embedded 是否启动带 Basic 认证的控制台
     * @throws Exception 应用启动、网络请求或响应解析失败
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void servesProject(boolean embedded) throws Exception {
        /*
         * 测试范围内的控制台传递引入 ORM，本例不使用主库，沿用轻量模板的排除策略。
         */
        try (var context = (ServletWebServerApplicationContext) SpringApplication.run(InitializrApplication.class,
                "--spring.autoconfigure.exclude=io.github.lbkones.dbaccess.Config",
                "--server.port=0", "--server.address=127.0.0.1", "--server.servlet.context-path=/app",
                "--easy4j.console.enabled=" + embedded, "--easy4j.console.username=reader",
                "--easy4j.console.password=pass-test", "--logging.level.root=WARN")) {
            var client = HttpClient.newHttpClient();
            var root = URI.create("http://127.0.0.1:" + context.getWebServer().getPort() + "/app/");
            var base = embedded ? root.resolve("e4j/initializr/") : root;
            var auth = "Basic " + Base64.getEncoder().encodeToString(
                    "reader:pass-test".getBytes(StandardCharsets.UTF_8));
            if (embedded) {
                for (String path : new String[]{"index.html", "catalog", "preview", "generate"}) {
                    var request = HttpRequest.newBuilder(base.resolve(path)).build();
                    assertEquals(401, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
                }
                var tools = HttpRequest.newBuilder(root.resolve("e4j/console/api/modules"))
                        .header("Authorization", auth).build();
                var response = client.send(tools, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                var tree = JsonMapper.shared().readTree(response.body()).findValue("tools");
                assertNotNull(tree);
                var tool = StreamSupport.stream(tree.spliterator(), false)
                        .filter(item -> "initializr".equals(item.path("id").asString()))
                        .findFirst().orElseThrow();
                assertEquals("/app/e4j/initializr/index.html", tool.path("url").asString());
                assertTrue(tool.path("available").asBoolean());
                assertEquals(404, client.send(HttpRequest.newBuilder(root.resolve("catalog")).build(),
                        HttpResponse.BodyHandlers.discarding()).statusCode());
            }
            for (String path : new String[]{"index.html", "app.js", "style.css", "catalog"}) {
                var get = HttpRequest.newBuilder(base.resolve(path));
                if (embedded) {
                    get.header("Authorization", auth);
                }
                var response = client.send(get.build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode(), path);
                assertFalse(response.body().isBlank());
                assertFalse(response.body().contains("pass-test"));
            }
            for (String path : new String[]{"preview", "generate"}) {
                var post = HttpRequest.newBuilder(base.resolve(path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(PROJECT));
                if (embedded) {
                    assertEquals(401, client.send(post.build(), HttpResponse.BodyHandlers.discarding()).statusCode());
                    post.header("Authorization", auth);
                }
                var result = client.send(post.build(), HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, result.statusCode());
                if ("preview".equals(path)) {
                    assertTrue(new String(result.body(), StandardCharsets.UTF_8).contains("NoteController.java"));
                } else {
                    assertEquals('P', result.body()[0]);
                    assertEquals('K', result.body()[1]);
                }
                /*
                 * 两个入口必须按同一规则校验完整请求。禁止悄悄忽略拼错的选项或截断小数端口。
                 */
                for (String invalid : List.of(
                        PROJECT.replace("\"starter\":", "\"starter\":\"other\",\"starter\":"),
                        PROJECT.replace("\"port\":", "\"unexpected\":1,\"port\":"),
                        PROJECT.replace("8080", "8080.5"), PROJECT + "{}")) {
                    post.POST(HttpRequest.BodyPublishers.ofString(invalid));
                    assertEquals(400, client.send(post.build(), HttpResponse.BodyHandlers.discarding()).statusCode());
                }
            }
        }
    }
}
