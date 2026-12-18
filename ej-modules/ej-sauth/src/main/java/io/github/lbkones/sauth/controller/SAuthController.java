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
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.core.Easy4jAuth;
import io.github.lbkones.sauth.core.loadauthority.LoadAuthorityApi;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.domain.*;
import io.github.lbkones.sauth.rpc.SauthRpc;
import io.github.lbkones.sauth.rpc.SauthRpcProvider;
import io.github.lbkones.sauth.session.SessionStrategy;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 为非租户认证中心提供内部 HTTP 接口，当前会话由认证拦截器核验。
 * 控制器无请求状态，新版 Nacos 客户端只读取当前调用者的身份快照。
 *
 * @author bokun.li
 * @date 2025-06-18
 */
@Hidden
@RestController
@RequestMapping("sauth")
public class SAuthController {

    @Autowired
    SessionStrategy sessionStrategy;

    /**
     * 按已认证的会话获取当前用户与权限。续期只能作用于调用者本人的会话。
     *
     * @param request 已由认证拦截器绑定身份的请求
     * @param response 返回身份时禁用缓存
     * @param seconds 可选续期秒数，不能超过服务端配置的有效期
     * @return 服务端核验后的当前身份，不包含原始会话实体
     * @throws EasyException 未持有业务会话或会话已失效
     */
    @PostMapping("remote/identity")
    public EasyResult<SauthRpc.Identity> remoteIdentity(HttpServletRequest request, HttpServletResponse response,
                                                        @RequestParam(name = "seconds", required = false) Integer seconds) {
        response.setHeader("Cache-Control", "no-store");
        /*
         * 只采用拦截器放入的会话。外部 Bearer 身份没有本地会话，不能换取业务令牌。
         */
        var online = (OnlineUserInfo) request.getAttribute(OnlineUserInfo.class.getName());
        if (online == null || online.getSession() == null || !online.getSession().isValid()) {
            throw new EasyException(BusCode.A00035);
        }
        var identity = SauthRpcProvider.snapshot(online);
        if (seconds != null) {
            int limit = Easy4j.getEjSysProperties().getSauth().getSessionExpireTimeSeconds();
            if (seconds < 1) throw new EasyException(BusCode.A00035);
            var session = sessionStrategy.refreshSession(identity.getToken(), Math.min(limit, seconds), TimeUnit.SECONDS);
            if (session == null || !session.isValid()) throw new EasyException(BusCode.A00035);
            identity.setExpiresAt(session.getExpireTimeSeconds());
        }
        return EasyResult.ok(identity);
    }

    @GetMapping("getOnlineUserByToken/{token}")
    public EasyResult<OnlineUserInfo> getOnlineUserByToken(@PathVariable String token) {
        OnlineUserInfo onlineUser = Easy4jAuth.getOnlineUser(token);
        return EasyResult.ok(onlineUser);
    }

    @GetMapping("isOnline")
    public EasyResult<Boolean> isOnline() {
        String token1 = Easy4jAuth.getToken();
        boolean isOnline = Easy4jAuth.isOnline(token1);
        return EasyResult.ok(isOnline);
    }

    @GetMapping("getToken")
    public EasyResult<String> getToken() {
        String token = Easy4jAuth.getToken();
        return EasyResult.ok(token);
    }

    @GetMapping("refreshToken")
    public EasyResult<String> refreshToken() {
        String token = Easy4jAuth.refreshToken(30, TimeUnit.MINUTES);
        return EasyResult.ok(token);
    }

    @GetMapping("getOnlineUserInfo")
    public EasyResult<OnlineUserInfo> getOnlineUserInfo() {
        OnlineUserInfo onlineUser = Easy4jAuth.getOnlineUser();
        return EasyResult.ok(onlineUser);
    }

    @GetMapping("logOut")
    public EasyResult<OnlineUserInfo> logOut() {
        OnlineUserInfo onlineUser = Easy4jAuth.logout();
        return EasyResult.ok(onlineUser);
    }

    @GetMapping("getSession/{token}")
    public EasyResult<SecuritySession> getSession(@PathVariable String token) {
        SecuritySession session = sessionStrategy.getSession(token);
        return EasyResult.ok(session);
    }

    @PostMapping("saveSession")
    public EasyResult<SecuritySession> saveSession(@RequestBody SecuritySession securitySession) {
        SecuritySession securitySession1 = sessionStrategy.saveSession(securitySession);
        return EasyResult.ok(securitySession1);
    }

    @DeleteMapping("deleteSession/{token}")
    public EasyResult<Object> deleteSession(@PathVariable String token) {
        sessionStrategy.deleteSession(token);
        return EasyResult.ok(null);
    }

    @GetMapping("getSessionByUserName/{username}")
    public EasyResult<SecuritySession> getSessionByUserName(@PathVariable String username) {
        SecuritySession sessionByUserName = sessionStrategy.getSessionByUserName(username);
        return EasyResult.ok(sessionByUserName);
    }

    @PostMapping("loadUserByUserName")
    public EasyResult<ISecurityEasy4jUser> loadUserByUserName(@RequestBody SecurityUser username) {
        ISecurityEasy4jUser byUserName = LoadUserApi.getByUserName(username);
        return EasyResult.ok(byUserName);
    }

    /**
     * 按认证服务端配置的会话有效期请求续期，续期窗口由存储策略判断。
     *
     * @param token 待续期的会话令牌
     * @return 包含当前会话的结果，会话不存在时数据为空
     */
    @GetMapping("refreshSession/{token}")
    public EasyResult<SecuritySession> refreshSession(@PathVariable String token) {
        int seconds = Easy4j.getEjSysProperties().getSauth().getSessionExpireTimeSeconds();
        return EasyResult.ok(sessionStrategy.refreshSession(token, seconds, TimeUnit.SECONDS));
    }

    @GetMapping("loadSecurityAuthoritiesByUsername/{username}")
    public EasyResult<Set<SecurityAuthority>> loadSecurityAuthoritiesByUsername(@PathVariable String username) {
        Set<SecurityAuthority> authorityList = LoadAuthorityApi.getAuthorityListByDb(username);
        return EasyResult.ok(authorityList);
    }

}
