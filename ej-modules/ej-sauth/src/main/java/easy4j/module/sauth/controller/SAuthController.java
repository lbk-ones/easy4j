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
package easy4j.module.sauth.controller;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.header.EasyResult;
import easy4j.module.sauth.core.Easy4jAuth;
import easy4j.module.sauth.core.loadauthority.LoadAuthorityApi;
import easy4j.module.sauth.core.loaduser.LoadUserApi;
import easy4j.module.sauth.domain.*;
import easy4j.module.sauth.session.SessionStrategy;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 供内部调用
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
