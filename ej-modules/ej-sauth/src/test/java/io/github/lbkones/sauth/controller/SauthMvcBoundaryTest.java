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

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.i18n.I18nUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.Config;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.webmvc.Easy4JWebMvcHandler;
import io.github.lbkones.webmvc.PerRequestInterceptor;
import io.github.lbkones.sauth.annotations.HasPermission;
import io.github.lbkones.sauth.annotations.HasRole;
import io.github.lbkones.sauth.annotations.NoLogin;
import io.github.lbkones.sauth.authentication.OAuth2IdentityProvider;
import io.github.lbkones.sauth.authorization.DefaultAuthorizationStrategy;
import io.github.lbkones.sauth.core.Easy4jAuth;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.filter.Easy4jSecurityFilterInterceptor;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.rbac.RbacTables;
import io.github.lbkones.sauth.rbac.RbacTables.Member;
import io.github.lbkones.sauth.rbac.RbacTables.Permission;
import io.github.lbkones.sauth.rbac.RbacTables.Role;
import io.github.lbkones.sauth.rbac.RbacTables.RolePermission;
import io.github.lbkones.sauth.rbac.RbacTables.Tenant;
import io.github.lbkones.sauth.rbac.RbacTables.UserRole;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.system.SysConstant;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.env.MockPropertySource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.method.HandlerMethod;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 经 MVC 分发和框架 SPI 拦截器验证账号、租户和授权边界。
 * 每个用例独占容器和线程绑定，结束后解除绑定并清理请求状态。
 */
class SauthMvcBoundaryTest {
    private final GenericApplicationContext application = new GenericApplicationContext();
    private final Easy4jContext context = new Config().easy4jContext();
    private Easy4j.EnvironmentScope scope;
    private MockMvc mvc;

    /**
     * 模拟未绑定租户和限定租户的外部令牌，保留实际授权策略、路由元数据和请求生命周期。
     */
    @BeforeEach
    void setUp() {
        application.setEnvironment(new MockEnvironment()
                .withProperty("easy4j.sauth.enabled", "true")
                .withProperty("easy4j.sauth.server", "true")
                .withProperty("easy4j.sauth.rbac-enabled", "true")
                .withProperty("easy4j.sauth.scan-package-prefix", "io.github.lbkones.sauth")
                .withProperty("easy4j.print-request-log", "false"));
        application.registerBean(SpringUtil.class);
        application.registerBean(Easy4jContext.class, () -> context);
        application.registerBean(DefaultAuthorizationStrategy.class);
        application.registerBean(OAuth2IdentityProvider.class, () -> token -> {
            var user = SecurityUser.of(7L, "lin", "林");
            switch (token) {
                case "tenant-one" -> user.setTenantId(1L);
                case "tenant-two" -> user.setTenantId(2L);
                case "valid" -> { return user; }
                default -> { return null; }
            }
            return user;
        });
        application.refresh();
        scope = Easy4j.useApplicationContext(application);
        mvc = MockMvcBuilders.standaloneSetup(new Orders())
                .addInterceptors(new PerRequestInterceptor()).build();
    }

    /**
     * 即使用例中断也要释放容器并隔离后续请求。
     */
    @AfterEach
    void close() {
        context.clearHash();
        MDC.remove(SysConstant.TRACE_ID_NAME);
        if (scope != null) scope.close();
        application.close();
    }

    /**
     * 免登录控制器上显式声明权限的方法仍须认证，请求头不能替代身份验证。
     *
     * @throws Exception 匿名访问公共接口失败时抛出
     */
    @Test
    void enforcesExplicitPermissionsOnPublicController() throws Exception {
        mvc.perform(get("/public")).andExpect(content().string("anonymous"));
        assertEquals(BusCode.A00029, denied(get("/orders")));
        assertEquals(BusCode.A00041, denied(get("/orders").header(SysConstant.EASY4J_NO_NEED_TOKEN, "1")));
        assertEquals(BusCode.A00034, denied(get("/orders").header("Authorization", "Bearer invalid")));
    }

    /**
     * 应用只扫描自己的包时，内置身份、退出、租户和远程会话接口仍须经过认证。
     * 保留登录入口的免登录注解，包外的其他控制器仅在显式声明授权规则时受限。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void protectsBuiltInControllersOutsideApplicationPackage() throws Exception {
        application.getEnvironment().getPropertySources().addFirst(new MockPropertySource("business-only")
                .withProperty("easy4j.sauth.scan-package-prefix", "cn.myapp"));
        var service = mock(SecurityService.class);
        mvc = MockMvcBuilders.standaloneSetup(new IdentityController(service), new SAuthController(),
                        new RbacController(mock(IDBAccess.class), mock(RbacService.class)),
                        new Orders(), new ExternalController())
                .addInterceptors(new PerRequestInterceptor()).build();

        mvc.perform(get("/external")).andExpect(content().string("public"));
        assertEquals(BusCode.A00029, denied(get("/orders")));
        assertEquals(BusCode.A00029, denied(get("/sauth/me")));
        assertEquals(BusCode.A00029, denied(post("/sauth/logout")));
        verify(service, never()).logout();
        assertEquals(BusCode.A00029, denied(get("/sauth/profile")));
        assertEquals(BusCode.A00029, denied(post("/sauth/remote/identity")));

        /*
         * 替代会话查询和结果消息来源，确认公开入口无需令牌，受保护入口能取得拦截器绑定的身份。
         */
        var online = new OnlineUserInfo(SecurityUser.of(7L, "lin", "林"));
        online.setAuthorityList(Set.of());
        try (var messages = mockStatic(I18nUtils.class); var auth = mockStatic(Easy4jAuth.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            mvc.perform(get("/sauth/login-options")).andExpect(status().isOk());
            auth.when(() -> Easy4jAuth.authentication(any(SecurityUser.class))).thenReturn(online);
            mvc.perform(get("/sauth/me").header(SysConstant.X_ACCESS_TOKEN, "test-session"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.username").value("lin"));
            mvc.perform(post("/sauth/logout").header(SysConstant.X_ACCESS_TOKEN, "test-session"))
                    .andExpect(status().isOk());
            verify(service).logout();
        }
    }

    /**
     * 关闭认证的普通查询只读取开关，后续开启认证的请求仍须通过权限校验。
     * 同一环境内的配置更新应当立即生效，不能复用上次请求的认证结论。
     *
     * @throws Exception 请求分发失败时抛出
     */
    @Test
    void checksOnlyRequiredSettingsAndHonorsChanges() throws Exception {
        /*
         * 给无关配置加上访问探针，捕获每次进入认证拦截器都绑定整个 easy4j 配置的回归。
         * 先验证关闭状态，再通过同一个 MVC 入口恢复登录要求。
         */
        var source = spy(new MockPropertySource("request-settings")
                .withProperty(SysConstant.EASY4J_SAUTH_ENABLE, "false")
                .withProperty("easy4j.server-port", "8180"));
        application.getEnvironment().getPropertySources().addFirst(source);
        mvc.perform(get("/orders")).andExpect(content().string("null"));
        verify(source, never()).getProperty("easy4j.server-port");
        source.setProperty(SysConstant.EASY4J_SAUTH_ENABLE, "true");
        assertEquals(BusCode.A00029, denied(get("/orders")));
    }

    /**
     * 只配置账号时普通业务请求仍须鉴权。低优先级配置源的显式开关也应覆盖列表默认值，
     * 请求判断不重复读取账号密码。
     *
     * @throws Exception 请求分发失败
     */
    @Test
    void protectsBusinessRequestsWhenOnlyAccountsAreConfigured() throws Exception {
        var env = new MockEnvironment();
        var accounts = spy(new MockPropertySource("fixed-accounts")
                .withProperty("easy4j.sauth.accounts[0].username", "viewer")
                .withProperty("easy4j.sauth.accounts[0].password", "test-only"));
        env.getPropertySources().addFirst(accounts);
        var interceptor = new Easy4jSecurityFilterInterceptor();
        var handler = new HandlerMethod(new Orders(), "orders");
        var request = new MockHttpServletRequest("GET", "/orders");
        var response = new MockHttpServletResponse();
        try (var ignored = Easy4j.useEnvironment(env)) {
            assertThrows(EasyException.class, () -> interceptor.preHandle(request, response, handler));
            verify(accounts, never()).getProperty("easy4j.sauth.accounts[0].password");
            env.setProperty("easy4j.sauth.enabled", "false");
            assertTrue(interceptor.preHandle(request, response, handler));
        }
    }

    /**
     * 令牌来源跟随当前环境。驼峰参数仍能绑定，错误的开关不能被当成关闭认证。
     *
     * @throws NoSuchMethodException 测试控制器入口不存在时抛出
     */
    @Test
    void readsTokenSourcePerEnvironmentAndRejectsInvalidSwitches() throws NoSuchMethodException {
        var interceptor = new Easy4jSecurityFilterInterceptor();
        var request = new MockHttpServletRequest("GET", "/orders");
        request.addHeader(SysConstant.X_ACCESS_TOKEN, "from-header");
        request.setCookies(new Cookie(SysConstant.X_ACCESS_TOKEN, "from-cookie"));
        assertEquals("from-header", interceptor.getToken(request));
        /*
         * 对同一个拦截器临时绑定另一个环境，退出后应恢复原应用的默认令牌来源。
         */
        var other = new MockEnvironment().withProperty("easy4j.sauth.tokenUseCookie", "true");
        try (var ignored = Easy4j.useEnvironment(other)) {
            assertEquals("from-cookie", interceptor.getToken(request));
            other.setProperty("easy4j.sauth.tokenUseCookie", "false");
            assertEquals("from-header", interceptor.getToken(request));
            other.setProperty(SysConstant.EASY4J_SAUTH_ENABLE, "invalid");
            var handler = new HandlerMethod(new Orders(), "orders");
            assertThrows(BindException.class,
                    () -> interceptor.preHandle(request, new MockHttpServletResponse(), handler));
        }
        assertEquals("from-header", interceptor.getToken(request));
    }

    /**
     * 应用可直接把根配置或完整认证对象放入属性源。缺少扁平子键时仍要按对象中的配置取令牌，
     * 原地修改开关应对下一次请求生效，且不需要绑定无关配置。
     *
     * @param supplyRoot 为真时提供根对象，否则只提供认证配置对象
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void honorsProgrammaticAuthenticationProperties(boolean supplyRoot) {
        var root = new EjSysProperties();
        var options = root.getSauth();
        options.setTokenUseCookie(true);
        var environment = new MockEnvironment();
        var source = spy(new MockPropertySource("object-settings")
                .withProperty("easy4j.server-port", "8080")
                .withProperty(supplyRoot ? "easy4j" : "easy4j.sauth", supplyRoot ? root : options));
        environment.getPropertySources().addFirst(source);
        var request = new MockHttpServletRequest();
        request.addHeader(SysConstant.X_ACCESS_TOKEN, "header-value");
        request.setCookies(new Cookie(SysConstant.X_ACCESS_TOKEN, "cookie-value"));
        try (var ignored = Easy4j.useEnvironment(environment)) {
            var interceptor = new Easy4jSecurityFilterInterceptor();
            assertEquals("cookie-value", interceptor.getToken(request));
            options.setTokenUseCookie(false);
            assertEquals("header-value", interceptor.getToken(request));
            verify(source, never()).getProperty("easy4j.server-port");
        }
    }

    /**
     * 已认证但无权限的本地会话在授权前绑定了用户和令牌。
     * 拒绝后同一线程处理匿名请求时，不得再观察到前一请求的身份。
     *
     * @throws Exception 公共接口分发失败时抛出
     */
    @Test
    void clearsRejectedSessionBeforeNextRequest() throws Exception {
        var online = new OnlineUserInfo(SecurityUser.of(7L, "lin", "林"));
        online.setAuthorityList(Set.of());
        try (var auth = mockStatic(Easy4jAuth.class)) {
            auth.when(() -> Easy4jAuth.authentication(any(SecurityUser.class))).thenReturn(online);
            assertEquals(BusCode.A00051, denied(get("/orders").header(SysConstant.X_ACCESS_TOKEN, "test-session")));
        }
        assertTrue(Easy4j.getUserContext().isEmpty());
        assertTrue(context.getThreadHashValue(SysConstant.X_ACCESS_TOKEN, SysConstant.X_ACCESS_TOKEN).isEmpty());
        assertNull(MDC.get(SysConstant.TRACE_ID_NAME));
        mvc.perform(get("/public")).andExpect(content().string("anonymous"));
    }

    /**
     * 模拟同一请求嵌套包含以及异步重派。内层结束时外层仍能使用身份，
     * 交给异步线程后只重建链路，不让原线程保留令牌。
     *
     * @throws NoSuchMethodException 测试控制器入口不匹配时抛出
     */
    @Test
    void keepsOuterRequestUntilAsyncHandoff() throws NoSuchMethodException {
        var request = new MockHttpServletRequest("GET", "/public");
        var response = new MockHttpServletResponse();
        var handler = new HandlerMethod(new Orders(), "current");
        var interceptor = new PerRequestInterceptor();
        assertTrue(interceptor.preHandle(request, response, handler));
        context.registerThreadHash(SysConstant.X_ACCESS_TOKEN, SysConstant.X_ACCESS_TOKEN, "session");
        String trace = MDC.get(SysConstant.TRACE_ID_NAME);
        assertNotNull(trace);
        request.setDispatcherType(DispatcherType.INCLUDE);
        assertTrue(interceptor.preHandle(request, response, handler));
        interceptor.afterCompletion(request, response, handler, null);
        assertEquals("session", context.getThreadHashValue(SysConstant.X_ACCESS_TOKEN,
                SysConstant.X_ACCESS_TOKEN).orElseThrow());
        assertEquals(trace, MDC.get(SysConstant.TRACE_ID_NAME));

        request.setDispatcherType(DispatcherType.REQUEST);
        interceptor.afterConcurrentHandlingStarted(request, response, handler);
        assertNull(MDC.get(SysConstant.TRACE_ID_NAME));
        assertTrue(context.getThreadHashValue(SysConstant.X_ACCESS_TOKEN, SysConstant.X_ACCESS_TOKEN).isEmpty());
        request.setDispatcherType(DispatcherType.ASYNC);
        assertTrue(interceptor.preHandle(request, response, handler));
        assertEquals(trace, MDC.get(SysConstant.TRACE_ID_NAME));
        interceptor.afterCompletion(request, response, handler, null);
        assertNull(MDC.get(SysConstant.TRACE_ID_NAME));
    }

    /**
     * 后置扩展主动中止请求时，前面已经获取资源的扩展仍须收到一次完成通知。
     *
     * @throws NoSuchMethodException 测试控制器入口不匹配时抛出
     */
    @Test
    void releasesOnlyAcceptedHandlersWhenLaterCheckStopsRequest() throws NoSuchMethodException {
        var request = new MockHttpServletRequest("GET", "/public");
        var response = new MockHttpServletResponse();
        var handler = new HandlerMethod(new Orders(), "current");
        var acquired = mock(Easy4JWebMvcHandler.class);
        var rejected = mock(Easy4JWebMvcHandler.class);
        when(acquired.preHandle(request, response, handler)).thenReturn(true);
        when(rejected.preHandle(request, response, handler)).thenReturn(false);
        var interceptor = interceptor(acquired, rejected);
        assertFalse(interceptor.preHandle(request, response, handler));
        interceptor.afterCompletion(request, response, handler, null);
        verify(acquired).afterCompletion(request, response, null, handler);
        verify(rejected, never()).afterCompletion(request, response, null, handler);
        assertNull(MDC.get(SysConstant.TRACE_ID_NAME));
    }

    /**
     * 保留最初的业务拒绝异常，附加扩展清理错误且不阻断其他扩展的释放。
     *
     * @throws NoSuchMethodException 测试控制器入口不匹配时抛出
     */
    @Test
    void preservesOriginalFailureWhileCompletingOtherHandlers() throws NoSuchMethodException {
        var request = new MockHttpServletRequest("GET", "/public");
        var response = new MockHttpServletResponse();
        var handler = new HandlerMethod(new Orders(), "current");
        var logging = mock(Easy4JWebMvcHandler.class);
        var acquired = mock(Easy4JWebMvcHandler.class);
        var rejected = mock(Easy4JWebMvcHandler.class);
        var refusal = new EasyException(BusCode.A00051);
        var cleanup = new IllegalStateException("模拟清理失败");
        when(logging.preHandle(request, response, handler)).thenReturn(true);
        when(acquired.preHandle(request, response, handler)).thenReturn(true);
        when(rejected.preHandle(request, response, handler)).thenThrow(refusal);
        doThrow(cleanup).when(logging).afterCompletion(request, response, refusal, handler);
        var interceptor = interceptor(logging, acquired, rejected);
        var failure = assertThrows(EasyException.class, () -> interceptor.preHandle(request, response, handler));
        assertSame(refusal, failure);
        assertArrayEquals(new Throwable[]{cleanup}, failure.getSuppressed());
        verify(acquired).afterCompletion(request, response, refusal, handler);
        assertNull(MDC.get(SysConstant.TRACE_ID_NAME));
    }

    /**
     * 在构造阶段限定本次请求的扩展顺序，离开后恢复项目原有 SPI 发现行为。
     *
     * @param handlers 本次模拟的扩展，按注册顺序执行
     * @return 已完成扩展注册的 MVC 拦截器
     */
    private PerRequestInterceptor interceptor(Easy4JWebMvcHandler... handlers) {
        try (var loader = mockStatic(ServiceLoaderUtil.class)) {
            loader.when(() -> ServiceLoaderUtil.loadList(Easy4JWebMvcHandler.class)).thenReturn(List.of(handlers));
            return new PerRequestInterceptor();
        }
    }

    /**
     * 同一账号在两个租户均有同名角色，只有首个租户拥有读取权限。
     * 绑定租户的令牌不可用请求头切换到有权租户。撤销授权后，原令牌也应被拒绝。
     *
     * @throws Exception 数据库建表或请求分发失败时抛出
     */
    @Test
    void checksTenantAndRevocationOnEachRequest() throws Exception {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            for (var model : RbacTables.models()) {
                try (var ddl = new DynamicDDL(db, null, model)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(false));
            application.getBeanFactory().registerSingleton("rbacService", new RbacService(orm));
            for (long id : List.of(1L, 2L)) {
                var tenant = new Tenant();
                tenant.setTenantId(id);
                tenant.setDisplayName("租户" + id);
                orm.save(tenant, Tenant.class);
                var member = new Member();
                member.setTenantId(id);
                member.setUserId(7L);
                orm.save(member, Member.class);
                var role = new Role();
                role.setTenantId(id);
                role.setRoleCode("manager");
                role.setDisplayName("管理");
                orm.save(role, Role.class);
                var assignment = new UserRole();
                assignment.setTenantId(id);
                assignment.setUserId(7L);
                assignment.setRoleCode("manager");
                orm.save(assignment, UserRole.class);
            }
            var permission = new Permission();
            permission.setTenantId(1L);
            permission.setPermissionCode("orders:read");
            permission.setDisplayName("读取订单");
            orm.save(permission, Permission.class);
            var grant = new RolePermission();
            grant.setTenantId(1L);
            grant.setRoleCode("manager");
            grant.setPermissionCode("orders:read");
            orm.save(grant, RolePermission.class);

            /*
             * 缺少租户、非法编号、非成员、同名角色权限不足，分别在不同步骤被拒绝。
             * 成功请求必须在控制器内取得已验证的租户，返回后解除线程绑定。
             */
            mvc.perform(get("/orders").header("Authorization", "Bearer tenant-one"))
                    .andExpect(content().string("1"));
            assertEquals(BusCode.A00034, denied(get("/orders").header("Authorization", "Bearer tenant-two")
                    .header("X-Tenant-Id", "1")));
            assertEquals(BusCode.A00034, denied(get("/orders").header("Authorization", "Bearer tenant-one")
                    .header("X-Tenant-Id", "1", "2")));
            denied(get("/orders").header("Authorization", "Bearer valid"));
            assertEquals(BusCode.A00034, denied(orders("invalid")));
            denied(orders("3"));
            assertEquals(BusCode.A00051, denied(orders("2")));
            mvc.perform(orders("1")).andExpect(content().string("1"));
            assertTrue(Easy4j.getUserContext().isEmpty());
            assertEquals(1, orm.delete(WhereBuild.get().eq("tenant_id", 1L), RolePermission.class));
            assertEquals(BusCode.A00051, denied(orders("1")));
        } finally {
            db.shutdown();
        }
    }

    /**
     * 固定用户身份，仅改变请求选择的租户。
     *
     * @param tenant 原始租户请求头
     * @return 受角色和权限共同保护的查询请求
     */
    private RequestBuilder orders(String tenant) {
        return get("/orders").header("Authorization", "Bearer valid").header("X-Tenant-Id", tenant);
    }

    /**
     * 仅接受授权链拒绝，避免将控制器未注册或内部错误当成权限拒绝。
     *
     * @param request 本次应拒绝的请求
     * @return 认证或授权异常的业务码
     */
    private String denied(RequestBuilder request) {
        /*
         * 模拟容器不安装异常解析器，直接观察拦截器原始异常。
         * perform 异常退出时还要显式恢复 MockMvc 留下的 Servlet 请求绑定。
         */
        var previous = RequestContextHolder.getRequestAttributes();
        try {
            var error = assertThrows(ServletException.class, () -> mvc.perform(request));
            return assertInstanceOf(EasyException.class, error.getCause()).getCode();
        } finally {
            RequestContextHolder.setRequestAttributes(previous);
        }
    }

    /**
     * 模拟没有认证注解且不在应用扫描范围内的其他控制器。
     */
    @RestController
    static class ExternalController {
        /**
         * 返回固定标记以确认请求到达处理方法。
         *
         * @return 公开访问标记
         */
        @GetMapping("/external")
        public String external() {
            return "public";
        }
    }

    /**
     * 通过公共入口和显式受限入口核对控制器方法的实际授权与线程身份。
     */
    @NoLogin
    @RestController
    static class Orders {
        /**
         * 读取当前线程可见的身份，不触发额外登录。
         *
         * @return 未登录时返回匿名标记，否则返回用户名
         */
        @GetMapping("/public")
        public String current() {
            var user = Easy4j.getUserContext();
            return user.isEmpty() ? "anonymous" : user.getUserName();
        }

        /**
         * 仅允许具备订单读取权限的管理角色访问。
         *
         * @return 已验证的租户编号
         */
        @HasPermission("orders:read")
        @HasRole("manager")
        @GetMapping("/orders")
        public String orders() {
            return String.valueOf(Easy4j.getUserContext().getTenantId());
        }
    }
}
