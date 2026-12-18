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
package io.github.lbkones.sauth.controller;

import io.github.lbkones.context.EventPublisher;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.core.SecurityService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * 通过实际认证配置和 Spring MVC 路由表校验业务入口和内部认证路由。
 * 直接调用控制器无法发现漏注册时请求被静态资源处理器接管的问题。
 */
class SauthRouteTest {

    /**
     * 仅加载 MVC 基础设施，不扫描控制器，保留认证配置的条件装配行为。
     */
    @EnableWebMvc
    static class MvcConfig {
    }

    /**
     * 本地服务端始终提供六个身份与登录校验接口，只有启用内置 RBAC 时才暴露六个租户查询接口。
     *
     * @param enabled 是否开启内置租户授权
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void registersBusinessRoutes(boolean enabled) {
        /*
         * 路由发现只需要控制器类型。延迟创建无关的远程加载器并关闭自动建表，
         * 避免测试依赖外部的服务注册中心或数据库。
         */
        new WebApplicationContextRunner()
                .withInitializer(context -> context.addBeanFactoryPostProcessor(
                        new LazyInitializationBeanFactoryPostProcessor()))
                .withUserConfiguration(MvcConfig.class, Config.class)
                .withBean(EventPublisher.class, () -> mock(EventPublisher.class))
                .withBean(IDBAccess.class, () -> mock(IDBAccess.class))
                .withBean(SecurityService.class, () -> mock(SecurityService.class))
                .withPropertyValues("easy4j.sauth.enabled=true", "easy4j.sauth.server=true",
                        "easy4j.sauth.rbac-enabled=" + enabled, "easy4j.sauth.register-to-nacos=false",
                        "easy4j.disabled.db.autoddl=true")
                .run(context -> {
                    var mappings = context.getBean(RequestMappingHandlerMapping.class);
                    var routes = new HashSet<String>();
                    mappings.getHandlerMethods().forEach((mapping, handler) -> {
                        for (String path : mapping.getPatternValues()) {
                            if (path.startsWith("/sauth/")) {
                                mapping.getMethodsCondition().getMethods()
                                        .forEach(method -> routes.add(method + " " + path));
                            }
                        }
                    });
                    var expected = new HashSet<>(Set.of("POST /sauth/login", "GET /sauth/me", "POST /sauth/logout",
                            "GET /sauth/login-options", "GET /sauth/challenge", "POST /sauth/email-code"));
                    if (enabled) {
                        expected.addAll(Set.of("GET /sauth/profile", "GET /sauth/applications",
                                "GET /sauth/menus", "GET /sauth/check", "GET /sauth/dictionaries",
                                "GET /sauth/settings"));
                    }
                    assertEquals(expected, routes);
                });
    }

    /**
     * 客户端默认也有注册开关，不能因此暴露认证端的内部会话接口。
     *
     * @param server 是否运行本地认证服务
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void restrictsNacosRoutesToProvider(boolean server) {
        new WebApplicationContextRunner()
                .withInitializer(context -> context.addBeanFactoryPostProcessor(
                        new LazyInitializationBeanFactoryPostProcessor()))
                .withUserConfiguration(MvcConfig.class, Config.class)
                .withBean(EventPublisher.class, () -> mock(EventPublisher.class))
                .withBean(IDBAccess.class, () -> mock(IDBAccess.class))
                .withBean(SecurityService.class, () -> mock(SecurityService.class))
                .withPropertyValues("easy4j.sauth.enabled=true", "easy4j.sauth.server=" + server,
                        "easy4j.sauth.register-to-nacos=true", "easy4j.disabled.db.autoddl=true")
                .run(context -> {
                    var mappings = context.getBean(RequestMappingHandlerMapping.class);
                    var paths = new HashSet<String>();
                    mappings.getHandlerMethods().keySet().forEach(mapping -> paths.addAll(mapping.getPatternValues()));
                    assertEquals(server, paths.contains("/sauth/remote/identity"));
                    assertEquals(server, paths.contains("/sauth/getSession/{token}"));
                    assertEquals(server, paths.contains("/sauth/saveSession"));
                });
    }
}
