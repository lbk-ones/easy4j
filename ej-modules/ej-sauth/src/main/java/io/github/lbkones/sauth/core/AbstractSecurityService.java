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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.webmvc.CookieUtil;
import io.github.lbkones.webmvc.WebContextUtil;
import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.session.SessionStrategy;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 提供会话查询、续期和注销的通用实现。认证子类提供会话存储与当前请求的安全上下文。
 *
 * @author bokun.li
 * @date 2025-05
 */
public abstract class AbstractSecurityService extends StandardResolve implements SecurityService {

    public abstract SessionStrategy getSessionStrategy();

    public abstract SecurityContext getSecurityContext();


    @Override
    public OnlineUserInfo logoutByUserName(String userName) {
        SessionStrategy sessionStrategy = getSessionStrategy();
        SecuritySession sessionByUserName = sessionStrategy.getSessionByUserName(userName);
        if (sessionByUserName != null) {
            sessionStrategy.deleteSession(sessionByUserName.getShaToken());
            getSecurityContext().removeSession();
            return sessionToSecurityUserInfo(sessionByUserName);
        } else {
            throw new EasyException(BusCode.A00037);
        }
    }

    /**
     * 优先读取当前 MVC 请求已验证的身份，兼容无本地会话的 OAuth2 请求。
     *
     * @return 当前身份，无有效认证时返回空
     */
    @Override
    public OnlineUserInfo getOnlineUser() {
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet
                && servlet.getRequest().getAttribute(OnlineUserInfo.class.getName()) instanceof OnlineUserInfo current) {
            return current;
        }
        SecurityContext securityContext = getSecurityContext();
        ISecurityEasy4jSession session = securityContext.getSession();
        if (session != null && session.isValid()) {
            return sessionToSecurityUserInfo(session);
        }
        return null;
    }

    @Override
    public OnlineUserInfo getOnlineUser(String token) {
        SessionStrategy sessionStrategy = getSessionStrategy();
        SecuritySession session = sessionStrategy.getSession(token);
        if (session != null && session.isValid()) {
            return sessionToSecurityUserInfo(session);
        }
        return null;
    }

    @Override
    public boolean isOnline(String token) {
        SessionStrategy sessionStrategy = getSessionStrategy();
        SecuritySession session = sessionStrategy.getSession(token);
        return session != null && session.isValid();
    }

    // 默认实现 返回null
    @Override
    public OnlineUserInfo authentication(ISecurityEasy4jUser securityUser, Consumer<AuthenticationContext> loginAware) {
        // by sub class impl
        return null;
    }

    /**
     * 注销当前用户的会话并移除请求内的身份缓存，启用 Cookie 时同步清除浏览器凭据。
     *
     * @return 注销前的在线信息，未登录时返回空
     */
    @Override
    public OnlineUserInfo logout() {
        OnlineUserInfo onlineUser = getOnlineUser();
        if (onlineUser != null && onlineUser.getSession()!=null) {
            ISecurityEasy4jSession session = onlineUser.getSession();
            String username = session.getUsername();
            String shaToken = session.getShaToken();
            SessionStrategy sessionStrategy = getSessionStrategy();
            if (Objects.nonNull(sessionStrategy) && StrUtil.isNotBlank(shaToken)) {
                sessionStrategy.deleteSession(shaToken);
                getSecurityContext().removeSession();
                getSecurityContext().removeSessionByToken(shaToken);
                onlineUser.clearAuthorityList(username);
                var attributes = RequestContextHolder.getRequestAttributes();
                if (attributes instanceof ServletRequestAttributes servlet) {
                    servlet.getRequest().removeAttribute(OnlineUserInfo.class.getName());
                    servlet.getRequest().removeAttribute(SysConstant.SESSION_USER);
                }
            }

            if (Easy4j.getSauthProperties().isTokenUseCookie()) {
                CookieUtil.removeCookie(WebContextUtil.getResponse(), SysConstant.X_ACCESS_TOKEN);
            }
        }
        return onlineUser;
    }

    @Override
    public String getToken() {
        OnlineUserInfo onlineUser = getOnlineUser();
        if (null != onlineUser) {
            ISecurityEasy4jSession session = onlineUser.getSession();
            if (null != session) {
                return session.getShaToken();
            } else {
                ISecurityEasy4jUser user = onlineUser.getUser();
                if (null != user) {
                    return user.getShaToken();
                }
            }
        }
        return null;
    }

    @Override
    public String refreshToken(int expireTime, TimeUnit timeUnit) {
        OnlineUserInfo onlineUser = getOnlineUser();
        if (onlineUser != null && onlineUser.getSession() != null) {
            String shaToken = onlineUser.getSession().getShaToken();
            SessionStrategy sessionStrategy = getSessionStrategy();
            var refreshed = sessionStrategy.refreshSession(shaToken, expireTime, timeUnit);
            return refreshed == null ? null : refreshed.getShaToken();
        }
        return null;
    }
}
