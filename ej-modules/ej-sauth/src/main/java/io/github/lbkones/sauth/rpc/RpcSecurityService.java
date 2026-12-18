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
package io.github.lbkones.sauth.rpc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.rpc.Easy4jRpcClient;
import io.github.lbkones.context.api.user.UserContext;
import io.github.lbkones.webmvc.CookieUtil;
import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.authentication.AuthenticationFactory;
import io.github.lbkones.sauth.authentication.AuthenticationType;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.*;
import io.github.lbkones.sauth.filter.Easy4jSecurityFilterInterceptor;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashSet;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 业务应用的远程认证入口。按部署方式使用 Nacos HTTP 接口或延迟取得 ej-rpc 代理。
 * 仅在当前请求保存服务端核验结果，每个新请求重新验证令牌和租户权限。
 */
public final class RpcSecurityService implements SecurityService {
    private static final String KEY = RpcSecurityService.class.getName();
    private final Easy4jContext context;
    private final SecurityContext sessions;
    private final String serviceName;
    private volatile SauthRpc remote;

    /**
     * 初始化客户端，不在容器刷新回调完成前查找代理。
     *
     * @param context 当前应用上下文
     * @param sessions 业务线程内的会话上下文
     * @param serviceName 认证服务在注册中心的逻辑名
     */
    public RpcSecurityService(Easy4jContext context, SecurityContext sessions, String serviceName) {
        this.context = context;
        this.sessions = sessions;
        this.serviceName = serviceName;
    }

    /**
     * 使用 Nacos 发现认证中心，沿用远程身份恢复、回调和退出清理规则。
     *
     * @param context 当前应用上下文
     * @param sessions 业务线程内的会话上下文
     */
    public RpcSecurityService(Easy4jContext context, SecurityContext sessions) {
        this(context, sessions, null);
        remote = new NacosSauthRpc(context);
    }

    /**
     * 按当前应用的引用配置取得单播客户端，未注册时禁止回退到其他认证来源。
     *
     * @return 当前应用复用的认证代理
     */
    private SauthRpc remote() {
        if (remote == null) {
            synchronized (this) {
                if (remote == null) {
                    remote = context.get(Easy4jRpcClient.class).reference(serviceName, SauthRpc.class);
                }
            }
        }
        return remote;
    }

    /**
     * 服务端已核验的会话快照。仅在当前调用范围内检查到期时间与撤销标记，
     * 原始签名、摘要盐始终由服务端持有。
     */
    private static final class RemoteSession extends SecuritySession {
        /**
         * 检查服务端签发的快照是否仍处于可用时段。
         *
         * @return 已到期或本地已清除时为假
         */
        @Override
        public boolean isValid() {
            return Integer.valueOf(0).equals(getIsInvalid()) && isNotExpired() && StrUtil.isNotBlank(getShaToken());
        }
    }

    /**
     * 把服务端授权还原为拦截器使用的对象。无效结果不进入上下文。
     *
     * @param data 服务端验证结果
     * @return 当前会话和权限，登录被拒绝时为空
     */
    private OnlineUserInfo snapshot(SauthRpc.Identity data) {
        if (data == null || data.getErrorCode() != null || data.getAuthorities() == null
                || StrUtil.hasBlank(data.getUsername(), data.getToken())) return null;
        var session = new RemoteSession();
        session.setUserId(data.getUserId());
        session.setTenantId(data.getTenantId());
        session.setUsername(data.getUsername());
        session.setUsernameCn(data.getName());
        session.setShaToken(data.getToken());
        session.setExpireTimeSeconds(data.getExpiresAt());
        if (!session.isValid()) return null;
        var user = SecurityUser.of(data.getUserId(), data.getUsername(), data.getName());
        user.setTenantId(data.getTenantId());
        user.setShaToken(data.getToken());
        user.setRoleCodeList(data.getAuthorities().stream().filter(SecurityAuthority::isEnabled)
                .map(SecurityAuthority::getRoleCode).filter(StrUtil::isNotBlank).distinct().toList());
        var online = new OnlineUserInfo(session, user);
        online.setAuthorityList(new LinkedHashSet<>(data.getAuthorities()));
        return online;
    }

    /**
     * 仅把密码登录或令牌验证请求发给认证端。认证成功后绑定请求身份再执行回调。
     *
     * @param input 密码凭据、访问令牌或 JWT
     * @param loginAware 可选的应用回调
     * @return 当前身份与服务端授权
     * @throws EasyException 不支持的方式或服务端拒绝认证
     */
    @Override
    public OnlineUserInfo authentication(ISecurityEasy4jUser input, Consumer<AuthenticationContext> loginAware) {
        CheckUtils.notNull(input, "securityUser");
        String type = input.getAuthenticationType();
        SauthRpc.Identity result;
        boolean login = AuthenticationType.UserNamePassword.name().equals(type);
        if (login) {
            result = remote().login(input.getUsername(), input.getPassword(), input.getTenantId(),
                    input.getIp(), input.getUserAgent(), input.getDeviceId());
        } else if (AuthenticationType.ShaToken.name().equals(type) || AuthenticationType.Jwt.name().equals(type)) {
            result = remote().verify(input.getShaToken(), AuthenticationType.Jwt.name().equals(type));
        } else {
            throw EasyException.wrap(BusCode.A00047, type);
        }
        var online = snapshot(result);
        if (online == null) {
            throw new EasyException(result == null || result.getErrorCode() == null ? BusCode.A00035 : result.getErrorCode());
        }
        sessions.setSession(online.getSession());
        context.registerThreadHash(KEY, KEY, online);
        Easy4jSecurityFilterInterceptor.bindUserCtx(online.getUser());
        if (login && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes web
                && web.getResponse() != null) {
            var auth = Easy4j.getEjSysProperties().getSauth();
            if (auth.isTokenUseCookie()) {
                CookieUtil.setCookie(web.getResponse(), SysConstant.X_ACCESS_TOKEN, result.getToken(),
                        auth.getSessionExpireTimeSeconds(), auth.getTokenUseCookiePath(), auth.getTokenUseCookieDomain(),
                        auth.isTokenUseCookieHttponly(), auth.isTokenUseCookieSecure(), auth.getTokenUseCookieSameSite());
            }
        }
        if (loginAware != null) {
            var callback = AuthenticationFactory.ctx(input);
            callback.setDbSession(online.getSession());
            callback.setDbUser(online.getUser());
            callback.setOnlineUserInfo(online);
            loginAware.accept(callback);
        }
        return online;
    }

    /**
     * 读取本次请求已核验的身份。
     *
     * @return 当前在线身份，没有有效会话时为空
     */
    @Override
    public OnlineUserInfo getOnlineUser() {
        var online = (OnlineUserInfo) context.getThreadHashValue(KEY, KEY).orElse(null);
        return online != null && online.getSession().isValid() ? online : null;
    }

    /**
     * 查询指定访问令牌，不修改调用线程绑定的当前身份。
     *
     * @param token 访问令牌
     * @return 认证端已验证的会话，失效时为空
     */
    @Override
    public OnlineUserInfo getOnlineUser(String token) {
        return StrUtil.isBlank(token) ? null : snapshot(remote().verify(token, false));
    }

    /**
     * 询问认证端当前令牌是否有效。
     *
     * @param token 访问令牌
     * @return 存在有效会话和可用账号时为真
     */
    @Override
    public boolean isOnline(String token) {
        return getOnlineUser(token) != null;
    }

    /**
     * 撤销当前会话，远程失败也需清除请求内缓存。
     *
     * @return 服务端确认撤销的身份，无有效会话时为空
     */
    @Override
    public OnlineUserInfo logout() {
        var online = getOnlineUser();
        if (online == null) return null;
        String token = online.getSession().getShaToken();
        try {
            return remote().revoke(token) ? online : null;
        } finally {
            ((RemoteSession) online.getSession()).setIsInvalid(1);
            sessions.removeSessionByToken(token);
            sessions.removeSession();
            context.clearThreadHash(KEY, KEY);
            context.clearThreadHash(UserContext.USER_CONTEXT_NAME, UserContext.USER_CONTEXT_NAME);
            context.clearThreadHash(SysConstant.X_ACCESS_TOKEN, SysConstant.X_ACCESS_TOKEN);
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes web) {
                web.getRequest().removeAttribute(OnlineUserInfo.class.getName());
                web.getRequest().removeAttribute(SysConstant.SESSION_USER);
                if (web.getResponse() != null && Easy4j.getEjSysProperties()
                        .getSauth().isTokenUseCookie()) {
                    CookieUtil.removeCookie(web.getResponse(), SysConstant.X_ACCESS_TOKEN);
                }
            }
        }
    }

    /**
     * 仅允许注销与已验证用户名一致的本次会话。
     *
     * @param userName 要注销的账号
     * @return 账号不匹配或会话无效时为空
     */
    @Override
    public OnlineUserInfo logoutByUserName(String userName) {
        var online = getOnlineUser();
        return online != null && online.getUserName().equals(userName) ? logout() : null;
    }

    /**
     * 获取当前业务请求的访问令牌。
     *
     * @return 未认证时为空
     */
    @Override
    public String getToken() {
        var online = getOnlineUser();
        return online == null ? null : online.getSession().getShaToken();
    }

    /**
     * 按认证端允许的续期窗口更新请求内到期时间。
     *
     * @param expireTime 正整数时长
     * @param timeUnit 时长单位，最小有效时长为一秒
     * @return 续期后有效的令牌，失效时为空
     */
    @Override
    public String refreshToken(int expireTime, TimeUnit timeUnit) {
        var online = getOnlineUser();
        if (online == null || timeUnit == null || timeUnit.toSeconds(expireTime) < 1) return null;
        var session = (RemoteSession) online.getSession();
        int seconds = (int) Math.min(Integer.MAX_VALUE, timeUnit.toSeconds(expireTime));
        Long expiry = remote().refresh(session.getShaToken(), seconds);
        session.setExpireTimeSeconds(expiry);
        return session.isValid() ? session.getShaToken() : null;
    }
}
