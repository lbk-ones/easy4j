/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.console;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.base.properties.ConsoleProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.server.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 控制台入口默认关闭，启用时必须提供访问凭据。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "easy4j.console", name = "enabled", havingValue = "true")
@Slf4j
public class ConsoleConfig {
    /**
     * 读取所属应用的控制台配置，注册同一应用的控制台 Servlet 并设置认证参数。
     *
     * @param context 本次处理所属的上下文
     * @return 带路径和认证参数的 Servlet 注册对象
     */
    @Bean
    public ServletRegistrationBean<ConsoleServlet> consoleServlet(ApplicationContext context) {
        ConsoleProperties properties = Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment()).getConsole();
        if (properties.getUsername() == null || properties.getUsername().isBlank()
                || properties.getPassword() == null || properties.getPassword().isBlank()) {
            throw new IllegalStateException("启用控制台时必须配置用户名和密码");
        }
        ServletRegistrationBean<ConsoleServlet> registration = new ServletRegistrationBean<>(new ConsoleServlet(context), "/e4j/console/*");
        registration.addInitParameter("enableBasicAuth", "true");
        registration.addInitParameter("username", properties.getUsername());
        registration.addInitParameter("password", properties.getPassword());
        return registration;
    }

    @Bean
    public ApplicationListener<ServletWebServerInitializedEvent> consoleAddressLogger() {
        return event -> {
            // 使用实际监听端口，兼容随机端口和配置的应用上下文路径。
            var context = event.getApplicationContext();
            if (context.getParent() != null && context.getServerNamespace() != null) {
                return;
            }
            String path = context.getServletContext().getContextPath();
            boolean ssl = context.getEnvironment().getProperty("server.ssl.enabled", Boolean.class, false);
            String scheme = ssl ? "https" : "http";
            log.info(LogUtil.compact("控制台页面地址 " + scheme + "://127.0.0.1:"
                    + event.getWebServer().getPort() + path + "/e4j/console/index.html"));
        };
    }
}
