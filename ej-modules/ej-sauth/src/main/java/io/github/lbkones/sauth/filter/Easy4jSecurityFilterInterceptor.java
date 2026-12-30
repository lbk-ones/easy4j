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
package io.github.lbkones.sauth.filter;

import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.user.UserContext;
import io.github.lbkones.webmvc.AbstractEasy4JWebMvcHandler;
import io.github.lbkones.webmvc.CookieUtil;
import io.github.lbkones.sauth.annotations.OpenApi;
import io.github.lbkones.sauth.authentication.OAuth2IdentityProvider;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.sauth.authentication.AuthenticationScopeType;
import io.github.lbkones.sauth.authentication.AuthenticationType;
import io.github.lbkones.sauth.authentication.IBearerAuthentication;
import io.github.lbkones.sauth.authentication.LoadAuthentication;
import io.github.lbkones.sauth.authorization.SecurityAuthorization;
import io.github.lbkones.sauth.core.Easy4jAuth;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.Environment;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Predicate;

/**
 * 在 MVC 请求进入控制器前按当前应用的配置执行认证、授权或网关身份传递。
 * 拦截器由框架复用，认证开关和令牌来源每次从当前环境读取，不保存请求的配置快照。
 */
public class Easy4jSecurityFilterInterceptor extends AbstractEasy4JWebMvcHandler {

    private static final SauthProperties DEFAULTS = new SauthProperties();
    private static final ConfigurationPropertyName ENABLED =
            ConfigurationPropertyName.of(SysConstant.EASY4J_SAUTH_ENABLE);
    private static final ConfigurationPropertyName USE_COOKIE =
            ConfigurationPropertyName.of(SysConstant.EASY4J_SAUTH_IS_USE_COOKIE);
    private static final Bindable<Boolean> SWITCH_TYPE = Bindable.of(boolean.class);

    SecurityAuthorization authorizationStrategy;

    IGatewayUserContext gatewayFilter = null;

    boolean hasGatewayError = false;


    public SecurityAuthorization getAuthorizationStrategy() {
        if (authorizationStrategy == null) {
            authorizationStrategy = SpringUtil.getBean(SecurityAuthorization.class);
        }
        return authorizationStrategy;
    }


    public Easy4jSecurityFilterInterceptor() {
    }

    /**
     * 仅读取当前请求需要的开关。未指定认证开关时，沿用账号列表决定的默认值。
     *
     * @param key 认证配置的规范键名
     * @param option 从默认配置或应用直接提供的配置对象中读取同一开关
     * @return 当前环境的开关值，无环境或未配置时返回默认值
     * @throws BindException 已配置的值无法解析为布尔值时抛出
     */
    private static boolean readSwitch(ConfigurationPropertyName key, Predicate<SauthProperties> option) {
        /*
         * 请求线程可能切换应用，配置源也可在运行期刷新。
         * 只查询单个键，避免反复构建整个 EjSysProperties 对象树。
         * 绑定失败时继续抛出异常，防止错误配置导致认证被关闭。
         */
        Environment environment = Easy4j.currentEnvironment();
        if (environment == null) {
            return option.test(DEFAULTS);
        }
        /*
         * 编程式配置源可直接提供整个配置对象。此时单独查找子键可能遗漏启用状态，
         * 须沿用完整绑定，保留对象与显式子键的覆盖顺序。
         */
        if (environment.containsProperty(SysConstant.PARAM_PREFIX)
                || environment.containsProperty("easy4j.sauth")) {
            return option.test(Easy4j.getEjSysPropertiesFromEnv(environment).getSauth());
        }
        /*
         * 未配置开关的请求无需创建 Binder。用 Boot 的配置源查找规范键以兼容
         * 环境变量和驼峰写法，实际值仍由 Binder 处理占位符及布尔转换。
         */
        var sources = ConfigurationPropertySources.get(environment);
        for (var source : sources) {
            if (source.getConfigurationProperty(key) != null) {
                return Binder.get(environment).bind(key, SWITCH_TYPE).orElse(option.test(DEFAULTS));
            }
        }
        /*
         * 所有配置源的显式开关优先，只有省略认证开关时才按固定账号列表推导默认值。
         */
        return key.equals(ENABLED) ? SauthProperties.hasFixedAccounts(sources) : option.test(DEFAULTS);
    }

    /**
     * 按当前应用配置读取访问令牌。启用 Cookie 时仅查询 Cookie，
     * 否则优先使用请求头并在值为空白时回退到请求参数。
     *
     * @param request 当前 HTTP 请求
     * @return 命中的令牌，未提供时返回 {@code null}
     * @throws BindException 令牌来源开关配置无效时抛出
     */
    public String getToken(HttpServletRequest request) {
        if (readSwitch(USE_COOKIE, SauthProperties::isTokenUseCookie)) {
            return CookieUtil.getCookie(request, SysConstant.X_ACCESS_TOKEN);
        }
        return StrUtil.blankToDefault(request.getHeader(SysConstant.X_ACCESS_TOKEN),
                request.getParameter(SysConstant.X_ACCESS_TOKEN));
    }

    /**
     * 在处理器调用前检查当前请求的身份及访问权限，并将已验证的身份绑定到请求上下文。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param handler 即将执行的控制器方法
     * @return 请求通过时返回 {@code true}
     * @throws BindException 认证开关配置无效时抛出
     * @throws EasyException 认证或授权未通过时抛出
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, HandlerMethod handler) {
        if (!readSwitch(ENABLED, SauthProperties::isEnabled)) {
            /*
             * 未开启本地认证的应用仍可使用网关身份。沿用已有扩展失败后的退让规则。
             */
            try {
                if (hasGatewayError) {
                    return true;
                }
                if (gatewayFilter == null) {
                    gatewayFilter = SpringUtil.getBean(IGatewayUserContext.class);
                }
                if (gatewayFilter != null) {
                    UserContext userContext = gatewayFilter.handlerFilter(request, response, handler);
                    if (userContext != null) {
                        userContext.setGateWay(true);
                        userContext.setEmpty(false);
                        GateWayFilterUtils.bindUserCtxFromGateway(() -> userContext, gatewayFilter.getUserContextName(), request);
                    }
                }
            } catch (Exception ignored) {
                hasGatewayError = true;
            }
            return true;
        }
        SecurityAuthorization authorizationStrategy1 = getAuthorizationStrategy();
        Method method = handler.getMethod();
        Class<?> beanType = handler.getBeanType();
        /*
         * 开放接口由其声明的认证方式处理，普通接口按原有顺序检查登录与访问权限。
         */
        if (method.isAnnotationPresent(OpenApi.class) || beanType.isAnnotationPresent(OpenApi.class)) {
            handlerOpenApi(request, handler, authorizationStrategy1);
        } else {

            String token = getToken(request);
            if (!authorizationStrategy1.isNeedLogin(handler, request, response)) {
                return true;
            }
            String authorization = request.getHeader("Authorization");
            if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
                authenticateBearer(request, handler, authorization.substring(7).trim());
                return true;
            }
            boolean b1 = authorizationStrategy1.needTakeToken(handler, request, response);
            OnlineUserInfo onlineUserInfo = null;
            if (b1) {
                if (StrUtil.isBlank(token)) {
                    throw EasyException.wrap(BusCode.A00029, SysConstant.X_ACCESS_TOKEN);
                }
                Easy4j.getContext().registerThreadHash(SysConstant.X_ACCESS_TOKEN, SysConstant.X_ACCESS_TOKEN, token);
                String header = request.getHeader(SysConstant.AUTHORIZATION_TYPE);

                SecurityUser securityUser = new SecurityUser();
                securityUser.setShaToken(token);
                securityUser.setScope(AuthenticationScopeType.Interceptor);
                if (StrUtil.isBlank(header) || StrUtil.equals(header, AuthenticationType.ShaToken.name())) {
                    securityUser.setAuthenticationType(AuthenticationType.ShaToken.name());
                } else if (StrUtil.equals(header, AuthenticationType.Jwt.name())) {
                    securityUser.setAuthenticationType(AuthenticationType.Jwt.name());
                }
                onlineUserInfo = Easy4jAuth.authentication(securityUser);

                ISecurityEasy4jUser user = onlineUserInfo.getUser();
                authorizationStrategy1.checkByUserInfo(user);
                if (
                        StrUtil.isNotBlank(user.getErrorCode())
                ) {
                    throw new EasyException(user.getErrorCode());
                }
                request.setAttribute(OnlineUserInfo.class.getName(), onlineUserInfo);
                bindUserCtx(user);
                request.setAttribute(SysConstant.SESSION_USER, user);
            } else {
                throw EasyException.wrap(BusCode.A00041);
            }
            authorizationStrategy1.authorization(request, onlineUserInfo, handler);
        }
        return true;
    }

    /**
     * 处理 OpenApi类型
     *
     * @param request                http请求体对象
     * @param handler 目标控制器方法
     * @param authorizationStrategy1 权限实现
     * @author bokun.li
     * @date 2025/11/14
     */
    private void handlerOpenApi(HttpServletRequest request, HandlerMethod handler,
                                SecurityAuthorization authorizationStrategy1) {
        Method method = handler.getMethod();
        Class<?> beanType = handler.getBeanType();
        OpenApi annotation = method.getAnnotation(OpenApi.class);
        if (annotation == null) {
            annotation = beanType.getAnnotation(OpenApi.class);
        }
        String tokenHeaderName = annotation.tokenHeaderName();
        AuthenticationType authenticationType = annotation.authenticationType();
        // headerValue 可能是 Basic Token 也可能是 Jwt Token 也可能是 Bearer Token 也可能是 Sha Token
        String headerValue = request.getHeader(tokenHeaderName);
        SecurityUser securityUser = new SecurityUser();
        securityUser.setShaToken(headerValue);
        securityUser.setAuthenticationType(authenticationType.name());
        securityUser.setOpenApiAuthenticationIs(true);
        securityUser.setScope(AuthenticationScopeType.Interceptor);
        handlerAccessToken(annotation, securityUser);
        if (AuthenticationType.BearerToken.name().equals(securityUser.getAuthenticationType())) {
            Class<? extends IBearerAuthentication> aClass = annotation.bearerImpl();
            IBearerAuthentication iBearerAuthentication = getInstance(aClass);
            securityUser.setBearerAuthentication(iBearerAuthentication);
        } else if (AuthenticationType.Other.name().equals(securityUser.getAuthenticationType())) {
            Class<? extends LoadAuthentication> aClass = annotation.otherImpl();
            LoadAuthentication iBearerAuthentication = getInstance(aClass);
            securityUser.setLoadAuthentication(iBearerAuthentication);
        }
        OnlineUserInfo onlineUserInfo = Easy4jAuth.authentication(securityUser, null);
        ISecurityEasy4jUser user = onlineUserInfo.getUser();
        authorizationStrategy1.checkByUserInfo(user);
        if (
                StrUtil.isNotBlank(user.getErrorCode())
        ) {
            throw new EasyException(user.getErrorCode());
        }
        bindUserCtx(user);
        request.setAttribute(OnlineUserInfo.class.getName(), onlineUserInfo);
        request.setAttribute(SysConstant.SESSION_USER, user);
        authorizationStrategy1.authorization(request, onlineUserInfo, handler);
    }

    /**
     * 校验第三方访问令牌并按本地有效成员关系授权，身份只在当前请求内生效。
     *
     * @param request 可用单个租户头选择未绑定的身份，不能覆盖令牌绑定的租户
     * @param handler 目标控制器方法
     * @param token 去除方案前缀的原始令牌
     * @throws EasyException 未启用令牌认证、账号不可用或缺少权限
     */
    private void authenticateBearer(HttpServletRequest request, HandlerMethod handler, String token) {
        var application = Easy4j.currentApplicationContext();
        var provider = application.getBeanProvider(OAuth2IdentityProvider.class).getIfAvailable();
        if (provider == null || StrUtil.isBlank(token)) throw new EasyException(BusCode.A00034);
        var user = provider.authenticate(token);
        if (user == null || !user.isEnabled() || !user.isAccountNonExpired()
                || !user.isAccountNonLocked() || !user.isCredentialsNonExpired()) {
            throw new EasyException(BusCode.A00034);
        }
        var rbac = application.getBeanProvider(RbacService.class).getIfAvailable();
        if (rbac != null) {
            /*
             * 已绑定的身份只能进入签发租户。无租户声明的外部身份仍按原有成员关系选择。
             * 拒绝重复头，防止代理和业务控制器分别取到不同的租户。
             */
            Long requested = user.getTenantId();
            var headers = request.getHeaders("X-Tenant-Id");
            if (headers.hasMoreElements()) {
                String header = headers.nextElement();
                if (headers.hasMoreElements() || !header.matches("[1-9][0-9]{0,18}")) {
                    throw new EasyException(BusCode.A00034);
                }
                Long tenant = Convert.toLong(header, null);
                if (tenant == null || !tenant.toString().equals(header) || requested != null && !requested.equals(tenant)) {
                    throw new EasyException(BusCode.A00034);
                }
                requested = tenant;
            }
            user.setTenantId(rbac.resolveTenant(user.getUserId(), requested));
        }
        var online = new OnlineUserInfo(user);
        online.handlerAuthorityList(user.getUsername());
        user.setRoleCodeList(online.getAuthorityList().stream().filter(SecurityAuthority::isEnabled).map(SecurityAuthority::getRoleCode)
                .filter(StrUtil::isNotBlank).distinct().toList());
        getAuthorizationStrategy().checkByUserInfo(user);
        getAuthorizationStrategy().authorization(request, online, handler);
        bindUserCtx(user);
        request.setAttribute(SysConstant.SESSION_USER, user);
        request.setAttribute(OnlineUserInfo.class.getName(), online);
    }

    @Nullable
    private <T> T getInstance(Class<T> aClass) {
        T iBearerAuthentication = null;
        try {
            iBearerAuthentication = ReflectUtil.newInstance(aClass);
        } catch (Throwable ignored) {
        }
        if (iBearerAuthentication == null) {
            List<T> load = ServiceLoaderUtil.loadList(aClass);
            if (ListTs.isEmpty(load)) {
                try {
                    iBearerAuthentication = SpringUtil.getBean(aClass);
                } catch (Exception ignored) {
                }
            } else {
                iBearerAuthentication = ListTs.get(load, 0);
            }
        }
        return iBearerAuthentication;
    }

    /**
     * 兼容获取AccessToken的值
     * 注解上的值
     * 环境变量
     * spring配置值
     *
     * @param annotation
     * @param securityUser
     */
    private static void handlerAccessToken(OpenApi annotation, SecurityUser securityUser) {
        String at = annotation.accessToken();
        if (StrUtil.isNotBlank(at)) {
            if (StrUtil.startWith(at, "$")) {
                String envName = at.substring(1);
                if (StrUtil.isNotBlank(envName)) {
                    at = System.getenv(envName);
                    securityUser.setAccessToken(at);
                }
            } else {
                String pAt = Easy4j.getProperty(at);
                if (StrUtil.isNotBlank(pAt)) {
                    securityUser.setAccessToken(pAt);
                }
            }
            if (StrUtil.isNotBlank(securityUser.getAccessToken())) {
                securityUser.setAuthenticationType(AuthenticationType.AccessToken.name());
            }
        }
    }

    public static void bindUserCtx(ISecurityEasy4jUser user) {
        UserContext userContext = new UserContext();
        userContext.setUserName(user.getUsername());
        userContext.setUserId(user.getUserId());
        userContext.setUserNameCn(user.getUsernameCn());
        userContext.setTenantId(user.getTenantId());
        userContext.setRoleCodeList(user.getRoleCodeList());
        bindUserContext(userContext);
    }

    public static void bindUserContext(UserContext uc) {
        Easy4jContext context = Easy4j.getContext();
        context.registerThreadHash(UserContext.USER_CONTEXT_NAME, UserContext.USER_CONTEXT_NAME, uc);
    }


    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Exception ex, HandlerMethod handler) {
    }

    @Override
    public Integer getOrder() {
        return Integer.MIN_VALUE;
    }
}
