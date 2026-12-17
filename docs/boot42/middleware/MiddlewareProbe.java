package io.github.lbkones.probe;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 单独启动每个候选 Starter，避免其余中间件的故障遮蔽当前失败。
 * 每次运行只创建一个上下文，并在检查结束或异常退出时关闭。
 */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
public class MiddlewareProbe {

    /**
     * 从命令行启动最小 Boot 应用并核对组件是否真正参与装配。
     *
     * @param args 唯一参数为 dubbo、redisson、springdoc 或 knife4j
     * @throws Exception 启动、查找组件或访问本地文档失败
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1 || Runtime.version().feature() != 17) {
            throw new IllegalArgumentException("请使用 Java 17 并指定一个验证目标");
        }
        /*
         * Dubbo 不连接注册中心，Redisson 延迟到首次数据操作时连接。
         * 文档探测只访问本进程在回环地址上分配的随机端口。
         */
        try (ConfigurableApplicationContext context = SpringApplication.run(MiddlewareProbe.class,
                "--spring.application.name=middleware-probe", "--server.address=127.0.0.1", "--server.port=0",
                "--dubbo.application.name=middleware-probe", "--dubbo.registry.address=N/A",
                "--dubbo.application.qos-enable=false", "--knife4j.enable=true",
                "--spring.redis.redisson.config={\"lazyInitialization\":true,"
                        + "\"singleServerConfig\":{\"address\":\"redis://127.0.0.1:1\"}}",
                "--spring.data.redis.port=1")) {
            switch (args[0]) {
                /*
                 * Dubbo 将应用配置交给自己的模型管理，Spring 容器应注册自动配置类。
                 */
                case "dubbo" -> context.getBean(Class.forName(
                        "org.apache.dubbo.spring.boot.autoconfigure.DubboAutoConfiguration"));
                case "redisson" -> context.getBean(Class.forName("org.redisson.api.RedissonClient"));
                case "springdoc", "knife4j" -> {
                    String port = context.getEnvironment().getRequiredProperty("local.server.port");
                    checkPage(port, "/v3/api-docs", "\"openapi\"");
                    if ("knife4j".equals(args[0])) {
                        checkPage(port, "/doc.html", "<html");
                    }
                }
                default -> throw new IllegalArgumentException(args[0]);
            }
            System.out.println("PASS " + args[0]);
        }
    }

    /**
     * 在回环地址验证文档，防止仅依据 Web 服务启动成功误判端点可用。
     *
     * @param port 当前上下文分配的端口
     * @param path 以斜线开头的文档路径
     * @param marker 预期出现的内容片段
     * @throws Exception 请求失败、状态码异常或正文缺少标记
     */
    private static void checkPage(String port, String path, String marker) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15)).build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        System.out.println(path + " " + response.statusCode());
        if (response.statusCode() != 200 || !response.body().contains(marker)) {
            throw new IllegalStateException(path + " 未返回预期文档");
        }
    }
}
