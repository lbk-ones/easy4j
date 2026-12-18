package io.github.lbkones.initializrstarter;

import io.github.lbkones.initializr.InitializrServlet;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;

import java.io.IOException;
import java.util.Map;

/**
 * 无需数据库的独立项目初始化器。默认仅监听本机，开启控制台认证后改用模块的受保护入口。
 * 监听端口和上下文路径可通过 Spring Boot 参数覆盖。
 */
@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
public class InitializrApplication {

    /**
     * 以本地开发工具的默认值启动。仅对该启动实例生效，避免影响依赖本构件的其他应用。
     *
     * @param args Spring Boot 启动参数
     */
    public static void main(String[] args) {
        var app = new SpringApplication(InitializrApplication.class);
        app.setDefaultProperties(Map.of("server.address", "127.0.0.1", "spring.application.name", "ej-initializr"));
        app.run(args);
    }

    /**
     * 独立使用时直接从网站根目录访问。启用控制台后仅保留受保护的入口。
     *
     * @return 独立页面和下载接口的注册信息
     * @throws IOException 目录或模板读取失败
     */
    @Bean
    @ConditionalOnProperty(prefix = "easy4j.console", name = "enabled", havingValue = "false", matchIfMissing = true)
    public ServletRegistrationBean<InitializrServlet> localInitializr() throws IOException {
        return new ServletRegistrationBean<>(new InitializrServlet(), "/*");
    }
}
