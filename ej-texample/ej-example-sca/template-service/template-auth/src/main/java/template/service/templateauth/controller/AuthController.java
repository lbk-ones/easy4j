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
package template.service.templateauth.controller;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.IFWhereBuild;
import io.github.lbkones.sauth.annotations.NoLogin;
import io.github.lbkones.sauth.core.Easy4jAuth;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityUser;

import io.github.lbkones.seed.CommonKey;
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


    /**
     * 为首次使用的本地演示账号创建用户，随后使用明文入参走标准登录流程。
     * 密码作为路径参数仅适用于隔离演示环境。
     *
     * @param username 本次演示的账号
     * @param password 本次请求的原始口令
     * @return 当前已认证用户的信息
     */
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
            idbAccess.save(securityUser, SecurityUser.class);
        }
        /*
         * 首次创建用户只入库存储加密结果，认证仍需使用原始口令。
         */
        securityUser.setPassword(password);
        Map<String, Object> extMap = MapUtil.newHashMap();
        extMap.put("test", "testValue");
        securityUser.setExtMap(extMap);

        Easy4jAuth.authentication(securityUser, null);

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