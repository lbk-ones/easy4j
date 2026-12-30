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

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.EventPublisher;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.core.SecurityService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

/**
 * 通过实际认证配置和 Spring MVC 路由表校验业务入口和内部认证路由。
 * 直接调用控制器无法发现漏注册时请求被静态资源处理器接管的问题。
 */
class SauthRouteTest {

    /**
     * 加载 MVC 基础设施和一条应用自己的业务路由，保留认证配置的条件装配行为。
     */
    @EnableWebMvc
    @RestController
    static class MvcConfig {
        /**
         * 模拟应用接口，认证前缀不能改变其路径。
         *
         * @return 固定的业务响应
         */
        @GetMapping("/orders")
        String orders() {
            return "orders";
        }
    }

    /**
     * 延迟创建与路由发现无关的远程加载器并关闭自动建表，避免依赖注册中心和数据库。
     *
     * @param prefix 认证接口前缀，空值表示完全不配置此属性
     * @return 只加载 MVC 和认证配置的独立测试容器构造器
     */
    private WebApplicationContextRunner mvc(String prefix) {
        var runner = new WebApplicationContextRunner()
                .withInitializer(context -> context.addBeanFactoryPostProcessor(
                        new LazyInitializationBeanFactoryPostProcessor()))
                .withUserConfiguration(MvcConfig.class, Config.class)
                .withBean(EventPublisher.class, () -> mock(EventPublisher.class))
                .withBean(IDBAccess.class, () -> mock(IDBAccess.class))
                .withBean(SecurityService.class, () -> mock(SecurityService.class))
                .withPropertyValues("easy4j.disabled.db.autoddl=true");
        return prefix == null ? runner : runner.withPropertyValues("easy4j.sauth.api-prefix=" + prefix);
    }

    /**
     * 只配置账号和密码时默认开放本地登录，内部接口须显式启用。关闭认证或切换客户端时均不注册本地入口。
     *
     * @param override 显式覆盖的认证配置项，空值表示沿用固定账号默认值
     * @param login 是否应提供本地身份接口
     * @param nacos 是否应提供内部会话接口
     */
    @ParameterizedTest
    @CsvSource({",true,false", "register-to-nacos=true,true,true",
            "enabled=false,false,false", "server=false,false,false"})
    void respectsFixedAccountDefaultsAndOverrides(String override, boolean login, boolean nacos) {
        var runner = mvc(null).withPropertyValues("easy4j.sauth.accounts[0].username=viewer",
                "easy4j.sauth.accounts[0].password=test-only-password");
        if (override != null) {
            runner = runner.withPropertyValues("easy4j.sauth." + override);
        }
        /*
         * 账号加载器在容器刷新期间读取当前环境，须在创建 Bean 前绑定。即使启动失败，也恢复先前的线程上下文。
         */
        var scope = new AtomicReference<Easy4j.EnvironmentScope>();
        try {
            runner.withInitializer(context -> scope.set(Easy4j.useApplicationContext(context)))
                    .run(context -> {
                        assertNull(context.getStartupFailure());
                        var mappings = context.getBean(RequestMappingHandlerMapping.class);
                        var paths = new HashSet<String>();
                        var controllers = new HashSet<Class<?>>();
                        mappings.getHandlerMethods().forEach((mapping, handler) -> {
                            paths.addAll(mapping.getPatternValues());
                            controllers.add(handler.getBeanType());
                        });
                        assertEquals(login, controllers.contains(IdentityController.class));
                        assertEquals(login, paths.contains("/sauth/login"));
                        assertEquals(nacos, controllers.contains(SAuthController.class));
                        assertEquals(nacos, paths.contains("/sauth/remote/identity"));
                    });
        } finally {
            if (scope.get() != null) scope.get().close();
        }
    }

    /**
     * 身份和租户查询接口共同使用规范化的前缀。比对完整路由表，确保没有保留未加前缀的别名。
     *
     * @param enabled 是否开启内置租户授权
     * @param prefix 配置中的原始前缀，未设置时保持原路径
     */
    @ParameterizedTest
    @CsvSource({"true,", "false,", "true,/api/v1", "false,/api/v1", "true,api/v1/"})
    void registersBusinessRoutes(boolean enabled, String prefix) {
        mvc(prefix).withPropertyValues("easy4j.sauth.enabled=true", "easy4j.sauth.server=true",
                        "easy4j.sauth.rbac-enabled=" + enabled, "easy4j.sauth.register-to-nacos=false")
                .run(context -> {
                    var mappings = context.getBean(RequestMappingHandlerMapping.class);
                    var routes = new HashSet<String>();
                    mappings.getHandlerMethods().forEach((mapping, handler) -> {
                        for (String path : mapping.getPatternValues()) {
                            mapping.getMethodsCondition().getMethods()
                                    .forEach(method -> routes.add(method + " " + path));
                        }
                    });
                    String base = prefix == null ? "/sauth/" : "/api/v1/sauth/";
                    var expected = new HashSet<>(Set.of("GET /orders", "POST " + base + "login",
                            "GET " + base + "me", "POST " + base + "logout", "GET " + base + "login-options",
                            "GET " + base + "challenge", "POST " + base + "email-code"));
                    if (enabled) {
                        for (String path : Set.of("profile", "applications", "menus",
                                "check", "dictionaries", "settings")) {
                            expected.add("GET " + base + path);
                        }
                    }
                    assertEquals(expected, routes);
                });
    }

    /**
     * Nacos 内部会话接口只在服务端提供，路径不受认证业务接口前缀影响。
     *
     * @param server 是否运行本地认证服务
     * @param prefix 认证业务接口前缀，未设置时保持原路径
     */
    @ParameterizedTest
    @CsvSource({"true,", "false,", "true,/api/v1"})
    void restrictsNacosRoutesToProvider(boolean server, String prefix) {
        mvc(prefix).withPropertyValues("easy4j.sauth.enabled=true", "easy4j.sauth.server=" + server,
                        "easy4j.sauth.register-to-nacos=true")
                .run(context -> {
                    var mappings = context.getBean(RequestMappingHandlerMapping.class);
                    var paths = new HashSet<String>();
                    mappings.getHandlerMethods().forEach((mapping, handler) -> {
                        if (handler.getBeanType() == SAuthController.class) {
                            paths.addAll(mapping.getPatternValues());
                        }
                    });
                    var internal = Set.of("/sauth/remote/identity", "/sauth/getOnlineUserByToken/{token}",
                            "/sauth/isOnline", "/sauth/getToken", "/sauth/refreshToken", "/sauth/getOnlineUserInfo",
                            "/sauth/logOut", "/sauth/getSession/{token}", "/sauth/saveSession",
                            "/sauth/deleteSession/{token}", "/sauth/getSessionByUserName/{username}",
                            "/sauth/loadUserByUserName", "/sauth/refreshSession/{token}",
                            "/sauth/loadSecurityAuthoritiesByUsername/{username}");
                    assertEquals(server ? internal : Set.of(), paths);
                });
    }
}
