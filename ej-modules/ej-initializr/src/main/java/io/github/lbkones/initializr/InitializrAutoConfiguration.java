package io.github.lbkones.initializr;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import java.io.IOException;

/**
 * 嵌入式入口仅在宿主明确开启控制台后注册。凭据使用当前应用配置，
 * 无需给控制台添加初始化器编译依赖，也不会默认开放匿名下载。
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "easy4j.console", name = "enabled", havingValue = "true")
public class InitializrAutoConfiguration {

    /**
     * 使用与控制台一致的认证参数保护页面、目录和生成接口。
     *
     * @param environment 当前宿主环境
     * @return 容器负责生命周期的 Servlet 注册
     * @throws IOException 模板资源读取失败
     * @throws IllegalStateException 宿主未提供完整凭据
     */
    @Bean
    public ServletRegistrationBean<InitializrServlet> initializrServlet(Environment environment) throws IOException {
        var console = Easy4j.getEjSysPropertiesFromEnv(environment).getConsole();
        if (StrUtil.isBlank(console.getUsername()) || StrUtil.isBlank(console.getPassword())) {
            throw new IllegalStateException("启用项目初始化器时必须配置控制台用户名和密码");
        }
        var registration = new ServletRegistrationBean<>(new InitializrServlet(), "/e4j/initializr/*");
        registration.addInitParameter("enableBasicAuth", "true");
        registration.addInitParameter("username", console.getUsername());
        registration.addInitParameter("password", console.getPassword());
        return registration;
    }
}
