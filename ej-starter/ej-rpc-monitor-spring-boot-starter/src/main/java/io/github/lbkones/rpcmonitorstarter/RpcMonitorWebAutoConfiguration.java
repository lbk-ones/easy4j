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
package io.github.lbkones.rpcmonitorstarter;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.rpcmonitor.query.RpcMonitorQuery;
import io.github.lbkones.rpcmonitor.query.RpcMonitorQueryAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * 在 Servlet 应用中装配独立的 RPC 监控入口。查询 Bean 由监控模块或应用提供。
 * 认证复用控制台凭据配置，Servlet 仅分发监控页面和查询接口。
 */
@AutoConfiguration(after = RpcMonitorQueryAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(RpcMonitorQuery.class)
public class RpcMonitorWebAutoConfiguration {

    /**
     * 注册独立入口和 Basic 认证参数，凭据由所属 Spring 应用提供。
     *
     * @param context 注册 Servlet 的应用上下文
     * @return 独立监控 Servlet 的注册信息
     */
    @Bean
    ServletRegistrationBean<RpcMonitorServlet> rpcMonitorServlet(ApplicationContext context) {
        var console = Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment()).getConsole();
        CheckUtils.checkNotTrue(console.getUsername() != null && !console.getUsername().isBlank()
                        && console.getPassword() != null && !console.getPassword().isBlank(),
                "启用独立 RPC 监控时必须配置 easy4j.console.username 和 easy4j.console.password");
        var registration = new ServletRegistrationBean<>(new RpcMonitorServlet(context), "/e4j/rpc-monitor/*");
        registration.addInitParameter("enableBasicAuth", "true");
        registration.addInitParameter("username", console.getUsername());
        registration.addInitParameter("password", console.getPassword());
        return registration;
    }
}
