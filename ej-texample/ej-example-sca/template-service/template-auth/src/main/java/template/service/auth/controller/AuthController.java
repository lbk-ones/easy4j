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
package template.service.auth.controller;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.collection.MapUtil;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.header.EasyResult;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.dbaccess.orm.conditions.FWhereBuild;
import easy4j.infra.dbaccess.orm.conditions.IFWhereBuild;
import easy4j.module.sauth.annotations.NoLogin;
import easy4j.module.sauth.core.Easy4jAuth;
import easy4j.module.sauth.encryption.IPwdEncryptionService;
import easy4j.module.sauth.domain.OnlineUserInfo;
import easy4j.module.sauth.domain.SecurityUser;

import easy4j.module.seed.CommonKey;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 鉴权
 *
 * @author bokun.li
 * @date 2025/6/17
 */
@RestController
@RequestMapping("/auth-apply")
public class AuthController {

    @Autowired
    IDBAccess idbAccess;

    @Autowired
    IPwdEncryptionService encryptionService;


    @NoLogin
    @PostMapping("/login/{username}/{password}")
    public EasyResult<Object> login(@PathVariable(name = "username") String username,
                                    @PathVariable(name = "password") String password) {
        SecurityUser securityUser = new SecurityUser();
        securityUser.setUsername(username);
        securityUser.setUsernameCn("测试姓名");
        securityUser.setPassword(password);
        securityUser.setDeptCode("A00001");
        securityUser.setDeptName("测试部门");
        securityUser.setCredentialsNonExpired(true);
        securityUser.setAccountNonExpired(true);
        securityUser.setAccountNonLocked(true);
        securityUser.setEnabled(true);
        IFWhereBuild<SecurityUser> equal = FWhereBuild.get(SecurityUser.class).eq(SecurityUser::getUsername, username);
        List<SecurityUser> securityUsers = idbAccess.query(equal, SecurityUser.class);
        if (ListTs.isEmpty(securityUsers)) {
            securityUser.setUserId(CommonKey.gennerLong());
            String s = RandomUtil.randomString(4);
            securityUser.setPwdSalt(s);
            String encrypt = encryptionService.encrypt(password, securityUser);
            securityUser.setPassword(encrypt);
            SecurityUser save = idbAccess.save(securityUser, SecurityUser.class);
            Easy4j.info("用户写入" + save);
        }
        // 不能使用加密之后的参数传进去
        securityUser.setPassword(password);
        Map<@Nullable String, @Nullable Object> extMap = MapUtil.newHashMap();
        extMap.put("test", "testValue");
        securityUser.setExtMap(extMap);

        OnlineUserInfo login = Easy4jAuth.authentication(securityUser, null);

        OnlineUserInfo onlineUser = Easy4jAuth.getOnlineUser();
        return EasyResult.ok(onlineUser.getUser());
    }

    @GetMapping("getOnlineUserByToken/{token}")
    public EasyResult<Object> getOnlineUserByToken(@PathVariable(name = "token") String token) {
        OnlineUserInfo onlineUser = Easy4jAuth.getOnlineUser(token);
        return EasyResult.ok(onlineUser.getUser());
    }

    @GetMapping("isOnline")
    public EasyResult<Object> isOnline() {
        String token1 = Easy4jAuth.getToken();
        boolean isOnline = Easy4jAuth.isOnline(token1);
        return EasyResult.ok(isOnline);
    }

    @GetMapping("getToken")
    public EasyResult<Object> getToken() {
        String token = Easy4jAuth.getToken();
        return EasyResult.ok(token);
    }

    @GetMapping("refreshToken")
    public EasyResult<Object> refreshToken() {
        String token = Easy4jAuth.refreshToken(30, TimeUnit.MINUTES);
        return EasyResult.ok(token);
    }

    @GetMapping("getOnlineUserInfo")
    public EasyResult<Object> getOnlineUserInfo() {
        OnlineUserInfo onlineUser = Easy4jAuth.getOnlineUser();
        return EasyResult.ok(onlineUser);
    }

    @GetMapping("logOut")
    public EasyResult<Object> logOut() {
        OnlineUserInfo onlineUser = Easy4jAuth.logout();
        return EasyResult.ok(onlineUser);
    }


}