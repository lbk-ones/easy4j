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
package io.github.lbkones.sauth.core;

import io.github.lbkones.sauth.login.LoginGuard;
import io.github.lbkones.sauth.login.LoginAuthentication;
import io.github.lbkones.sauth.login.LoginDenied;
import io.github.lbkones.sauth.authentication.AuthenticationType;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.authentication.AuthenticationScopeType;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.authentication.AuthenticationCore;
import io.github.lbkones.sauth.authentication.AuthenticationFactory;
import io.github.lbkones.sauth.authorization.SecurityAuthorization;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.session.SessionStrategy;

import java.util.function.Consumer;


/**
 * 按请求选择认证器、验证凭据与租户，在全部校验通过后创建或绑定会话。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class Easy4jSecurityService extends AbstractSecurityService {


    SessionStrategy sessionStrategy;
    SecurityContext securityContext;


    SecurityAuthorization authorizationStrategy;

    private final java.util.Map<String, AuthenticationCore> customAuthenticators;

    /**
     * 按传统方式创建只使用内置认证器和 SPI 扩展的服务。
     *
     * @param sessionStrategy 会话存储
     * @param authorizationStrategy 授权策略
     * @param securityContext 请求上下文
     */
    public Easy4jSecurityService(
            SessionStrategy sessionStrategy,
            SecurityAuthorization authorizationStrategy,
            SecurityContext securityContext
    ) {
        this(sessionStrategy, authorizationStrategy, securityContext, java.util.List.of());
    }

    /**
     * 启动时建立本应用的认证器索引，避免跨 Spring 容器共享有依赖的 Bean。
     *
     * @param sessionStrategy 会话存储
     * @param authorizationStrategy 授权策略
     * @param securityContext 请求上下文
     * @param authenticators 当前应用注册的认证器，同名 Bean 将导致启动失败
     */
    public Easy4jSecurityService(SessionStrategy sessionStrategy,
                                SecurityAuthorization authorizationStrategy,
                                SecurityContext securityContext,
                                java.util.List<AuthenticationCore> authenticators) {
        this.customAuthenticators = authenticators.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                AuthenticationCore::getName, java.util.function.Function.identity()));
        this.sessionStrategy = sessionStrategy;
        this.authorizationStrategy = authorizationStrategy;
        this.securityContext = securityContext;
    }

    @Override
    public SecurityContext getSecurityContext() {
        return securityContext;
    }


    @Override
    public SessionStrategy getSessionStrategy() {
        return sessionStrategy;
    }

    @Override
    public SecurityAuthorization getAuthorizationStrategy() {
        return authorizationStrategy;
    }


    /**
     * 先验证凭据，再校验租户和会话归属，最终绑定请求身份。
     *
     * @param securityUser 本次请求的凭据和租户选择
     * @param loginAware 认证成功回调，可为空
     * @return 已认证用户、本次会话及授权
     * @throws EasyException 身份、租户或会话无效
     */
    @Override
    public OnlineUserInfo authentication(ISecurityEasy4jUser securityUser, Consumer<AuthenticationContext> loginAware) {
        if (securityUser == null) throw new EasyException("Please provide the user information");
        String type = securityUser.getAuthenticationType();
        AuthenticationCore authenticationCore = type == null ? null : customAuthenticators.get(type);
        if (authenticationCore == null) {
            authenticationCore = AuthenticationFactory.get(type);
        }
        /*
         * 启用交互登录策略时，禁止通过旧式 Basic 或直接以 JWT 类型提交密码跳过挑战。
         * 已签发的 JWT 仍通过拦截器作用域正常验证。
         */
        if (customAuthenticators.get(AuthenticationType.UserNamePassword.name()) instanceof LoginAuthentication
                && (AuthenticationType.Basic.name().equals(type) || AuthenticationType.Jwt.name().equals(type)
                && securityUser.getScope() == AuthenticationScopeType.Authentication)) {
            throw new LoginDenied("invalid_credentials", 401);
        }
        AuthenticationContext ctx = AuthenticationFactory.ctx(securityUser);
        ctx.setCheckSession(securityUser.getCheckSession() == null || securityUser.getCheckSession());
        authenticationCore.querySession(ctx);
        ctx.checkError();

        authenticationCore.queryUser(ctx);
        ctx.checkError();

        /*
         * 本地租户登录时不复用其他租户的会话，令牌访问只信任已持久化的租户。
         */
        boolean rbac = Easy4j.getEjSysProperties().getSauth().isRbacEnabled();
        if (rbac && securityUser.getScope() == AuthenticationScopeType.Authentication) {
            ctx.setDbSession(null);
        }
        /*
         * 单点登录 Cookie 只供授权端点使用，不能以同一串值替代业务访问令牌。
         */
        if (ctx.getDbSession() instanceof SecuritySession stored && stored.isPortalSession()
                || !LoginGuard.sessionCurrent(ctx.getDbUser(), ctx.getDbSession())) {
            throw new EasyException(BusCode.A00035);
        }
        initTenantId(securityUser, ctx);

        authenticationCore.verifyPre(ctx);
        ctx.checkError();

        authenticationCore.verify(ctx);
        ctx.checkError();

        if (!authenticationCore.checkUser(ctx)) {
            throw new EasyException(BusCode.A00036);
        }
        if (rbac) {
            var access = Easy4j.currentApplicationContext().getBean(RbacService.class);
            var identity = ctx.getDbUser();
            var session = ctx.getDbSession();
            if (session != null && (!java.util.Objects.equals(identity.getUserId(), session.getUserId())
                    || session.getTenantId() == null)) {
                throw new EasyException(BusCode.A00035);
            }
            Long requested = session == null ? securityUser.getTenantId() : session.getTenantId();
            Long tenant = access.resolveTenant(identity.getUserId(), requested);
            securityUser.setTenantId(tenant);
            identity.setTenantId(tenant);
        }
        ISecurityEasy4jSession dbReqSession = ctx.getDbSession();
        if (null == dbReqSession) {
            SecuritySession init = new SecuritySession().init(securityUser);
            init.setUserId(ctx.getDbUser().getUserId());
            init.setUsername(ctx.getDbUser().getUsername());
            saveSession(init);
            ctx.setDbSession(init);
        }
        authenticationCore.refreshSession(ctx);
        ctx.checkError();

        OnlineUserInfo onlineUserInfo = authenticationCore.genOnlineUserInfo(ctx);
        ctx.checkError();

        authenticationCore.bindSessionToCtx(ctx);
        ctx.checkError();
        if (null != loginAware) {
            loginAware.accept(ctx);
        }
        return onlineUserInfo;
    }

    private static void initTenantId(ISecurityEasy4jUser securityUser, AuthenticationContext ctx) {
        ISecurityEasy4jUser dbUser = ctx.getDbUser();
        if (dbUser != null && securityUser != null) {
            ISecurityEasy4jSession dbSession = ctx.getDbSession();
            // 优先级 reqTenantId > sessionTenantId > dbTenantId
            Long reqTenantId = securityUser.getTenantId();
            Long dbTenantId = dbUser.getTenantId();
            Long sessionTenantId = dbSession == null ? null : dbSession.getTenantId();
            Long finalTenantId = reqTenantId != null ? reqTenantId : sessionTenantId != null ? sessionTenantId : dbTenantId;
            if (securityUser.getTenantId() == null) {
                securityUser.setTenantId(finalTenantId);
            }
            if (dbUser.getTenantId() == null) {
                dbUser.setTenantId(finalTenantId);
            }
        }
    }

    /**
     * 几种选择
     * 1、存入数据库
     * 2、存入redis
     * 3、存入内存
     *
     * @param init
     */
    private void saveSession(SecuritySession init) {
        SessionStrategy sessionStrategy1 = getSessionStrategy();
        sessionStrategy1.saveSession(init);
    }
}
