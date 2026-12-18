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

import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.authentication.AuthenticationType;
import io.github.lbkones.sauth.authentication.LoadAuthentication;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityUser;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * static security impl
 *
 * @author bokun.li
 * @date 2025/6/5
 */
public class Easy4jAuth {
    private static SecurityService bean;

    private static Optional<SecurityService> get() {
        if (bean == null) {
            synchronized (Easy4jAuth.class) {
                bean = SpringUtil.getBean(SecurityService.class);
            }
        }
        return Optional.ofNullable(bean);
    }

    public static OnlineUserInfo getOnlineUser() {
        return get()
                .map(SecurityService::getOnlineUser)
                .orElse(new OnlineUserInfo());
    }

    /**
     * 获取用户信息
     */
    public static Optional<ISecurityEasy4jUser> getUser() {
        return get()
                .map(SecurityService::getOnlineUser)
                .map(OnlineUserInfo::getUser);
    }

    /**
     * 获取会话信息
     */
    public static Optional<ISecurityEasy4jSession> getSession() {
        return get()
                .map(SecurityService::getOnlineUser)
                .map(OnlineUserInfo::getSession);
    }

    public static OnlineUserInfo getOnlineUser(String token) {
        return get()
                .map(e -> e.getOnlineUser(token))
                .orElse(new OnlineUserInfo());
    }

    public static boolean isOnline(String token) {
        return get()
                .map(e -> e.isOnline(token))
                .orElse(false);
    }

    /**
     * 使用账号密码登录并解析租户授权，可从服务方法或控制器调用。
     *
     * @param username 登录账号
     * @param password 原始密码
     * @param tenantId 选择的租户编号，只有一个有效租户时可为空
     * @return 认证成功后的会话和本次授权
     */
    public static OnlineUserInfo login(String username, String password, Long tenantId) {
        var user = new SecurityUser();
        user.setUsername(username);
        user.setPassword(password);
        user.setTenantId(tenantId);
        return authentication(user);
    }

    public static OnlineUserInfo authentication(ISecurityEasy4jUser securityUser) {
        return get()
                .map(e -> e.authentication(securityUser, null))
                .orElse(new OnlineUserInfo());
    }

    public static OnlineUserInfo authentication(ISecurityEasy4jUser securityUser, LoadAuthentication loadAuthentication) {
        if (loadAuthentication != null && securityUser != null) {
            securityUser.setAuthenticationType(AuthenticationType.Other.name());
            securityUser.setLoadAuthentication(loadAuthentication);
        }
        return get()
                .map(e -> e.authentication(securityUser, null))
                .orElse(new OnlineUserInfo());
    }


    public static OnlineUserInfo authentication(ISecurityEasy4jUser securityUser,String authenticationType, Consumer<AuthenticationContext> loginAware) {
        if (securityUser != null) {
            securityUser.setAuthenticationType(authenticationType);
        }
        return get()
                .map(e -> e.authentication(securityUser, loginAware))
                .orElse(new OnlineUserInfo());
    }

    public static OnlineUserInfo authentication(Long userId, String username, String usernameCn) {
        return get()
                .map(e -> e.authentication(SecurityUser.of(userId, username, usernameCn), null))
                .orElse(new OnlineUserInfo());
    }

    public static OnlineUserInfo authentication(Long userId, String username, String usernameCn, Consumer<AuthenticationContext> loginAware) {
        return get()
                .map(e -> e.authentication(SecurityUser.of(userId, username, usernameCn), loginAware))
                .orElse(new OnlineUserInfo());
    }

    public static OnlineUserInfo logout() {
        return get()
                .map(SecurityService::logout)
                .orElse(new OnlineUserInfo());
    }

    public static OnlineUserInfo logoutByUserName(String userName) {
        return get()
                .map(e -> e.logoutByUserName(userName))
                .orElse(new OnlineUserInfo());
    }

    public static String getToken() {
        return get().map(SecurityService::getToken).orElse(null);
    }

    public static String refreshToken(int expireTime, TimeUnit timeUnit) {
        return get().map(e -> e.refreshToken(expireTime, timeUnit)).orElse(null);
    }
}
