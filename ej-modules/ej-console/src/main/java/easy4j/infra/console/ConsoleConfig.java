package easy4j.infra.console;

import easy4j.infra.base.properties.ConsoleProperties;
import easy4j.infra.base.starter.env.Easy4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 控制台入口默认关闭，启用时必须提供访问凭据。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "easy4j.console", name = "enabled", havingValue = "true")
public class ConsoleConfig {
    @Bean
    public ServletRegistrationBean<ConsoleServlet> consoleServlet() {
        ConsoleProperties properties = Easy4j.getEjSysProperties().getConsole();
        if (properties.getUsername() == null || properties.getUsername().isBlank()
                || properties.getPassword() == null || properties.getPassword().isBlank()) {
            throw new IllegalStateException("启用控制台时必须配置用户名和密码");
        }
        ServletRegistrationBean<ConsoleServlet> registration = new ServletRegistrationBean<>(new ConsoleServlet(), "/e4j/console/*");
        registration.addInitParameter("enableBasicAuth", "true");
        registration.addInitParameter("username", properties.getUsername());
        registration.addInitParameter("password", properties.getPassword());
        return registration;
    }
}
