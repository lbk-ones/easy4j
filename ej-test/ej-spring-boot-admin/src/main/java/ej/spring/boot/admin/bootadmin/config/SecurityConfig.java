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
package ej.spring.boot.admin.bootadmin.config;

import de.codecentric.boot.admin.server.config.AdminServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;

/**
 * 为独立的 Admin 监控服务配置登录页和实例注册认证。所有路径均由当前监控前缀生成。
 */
@Configuration
public class SecurityConfig {
    private final AdminServerProperties adminServer;

    /**
     * 复用 Admin 绑定的上下文前缀，避免前缀改变后公开或保护错误的路径。
     *
     * @param adminServer 当前监控服务属性
     */
    public SecurityConfig(AdminServerProperties adminServer) {
        this.adminServer = adminServer;
    }

    /**
     * 保留表单登录、HTTP Basic 和原有的跨站请求伪造防护例外。
     *
     * @param http 当前应用的 Servlet 安全配置
     * @return 由容器管理的过滤器链
     * @throws Exception 安全链创建失败
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        SavedRequestAwareAuthenticationSuccessHandler successHandler = new SavedRequestAwareAuthenticationSuccessHandler();
        successHandler.setTargetUrlParameter("redirectTo");
        successHandler.setDefaultTargetUrl(adminServer.path("/"));
        successHandler.setAlwaysUseDefaultTargetUrl(true);

        /*
         * Spring Security 7 使用路径匹配与 Lambda 配置。实例注册不依赖浏览器令牌，
         * 仍须经身份认证。仅静态资源和登录页可匿名读取。
         */
        http.authorizeHttpRequests(requests -> requests
                        .requestMatchers(adminServer.path("/assets/**"), adminServer.path("/login")).permitAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form.loginPage(adminServer.path("/login")).successHandler(successHandler))
                .logout(logout -> logout.logoutUrl(adminServer.path("/logout"))
                        .logoutSuccessUrl(adminServer.path("/login?logout")))
                .httpBasic(Customizer.withDefaults())
                .csrf(csrf -> csrf.ignoringRequestMatchers(
                        adminServer.path("/logout"), adminServer.path("/instances"), adminServer.path("/actuator/**")));

        return http.build();
    }
}
