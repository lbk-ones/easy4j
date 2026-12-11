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
package easy4j.module.sauth.core.loaduser;

import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.collection.MapUtil;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.exception.EasyException;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.module.sauth.domain.ISecurityEasy4jUser;
import easy4j.module.sauth.domain.SecurityUser;
import easy4j.module.sauth.encryption.IPwdEncryptionService;

import java.util.Date;

/**
 * 查询用户信息的入口
 *
 * @author bokun.li
 * @date 2025-07-26
 */
public final class LoadUserApi {

    private static LoadUserByDb loadUserByDb;
    private static LoadUserByRpc loadUserByRpc;


    private static LoadUserByDb getLoadUserByDb() {
        if (loadUserByDb == null) {
            loadUserByDb = SpringUtil.getBean(LoadUserByDb.class);
        }
        if (!loadUserByDb.select()) {
            //Easy4j.error("not select load user rule ! please check");
            return null;
        }
        return loadUserByDb;
    }

    private static LoadUserByRpc getLoadUserByRpc() {
        if (loadUserByRpc == null) {
            loadUserByRpc = SpringUtil.getBean(LoadUserByRpc.class);
        }
        if (!loadUserByRpc.select()) {
            Easy4j.error("not select load user rpc rule ! please check");
            return null;
        }
        return loadUserByRpc;
    }

    // 是否应该调用RPC去查询
    // 如果手动配置了直接查询数据库那就查询数据库（easy4j.direct-query-user-db=true）
    // 如果表示了是服务端那么就查询数据库
    // 如果没有手动配置直接查数据库
    // 返回true代表查询数据库
    private static LoadUserBy loadUserBy() {
        LoadUserBy loadUserByDb1 = getLoadUserByDb();
        if (loadUserByDb1 != null) return loadUserByDb1;
        LoadUserByRpc loadUserByRpc1 = getLoadUserByRpc();
        if (null == loadUserByRpc1) {
            throw new EasyException("not determine user load rule please check!");
        }
        return loadUserByRpc1;
    }

    public static ISecurityEasy4jUser getByUserName(ISecurityEasy4jUser userName) {
        LoadUserBy loadUserBy = loadUserBy();
        return loadUserBy.loadUserByUserName(userName);
    }

    public static ISecurityEasy4jUser getUserByUserId(long userId) {
        return null;
    }


    public static ISecurityEasy4jUser getSimpleUser() {
        String username = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_USERNAME);
        String password = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_PASSWORD);
        if (StrUtil.isAllNotBlank(username, password)) {
            // from env
            if (password.startsWith("$")) {
                password = System.getenv(password.substring(1));
                if (StrUtil.isNotBlank(password)) {
                    return null;
                }
            }
            String username_CN = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_USERNAME_CN);
            SecurityUser securityUserInfo = new SecurityUser();
            securityUserInfo.setUsername(username);
            String salt = RandomUtil.randomString(4);
            securityUserInfo.setPwdSalt(salt);
            securityUserInfo.setCreateTime(new Date());
            securityUserInfo.setUsernameCn(username_CN);
            securityUserInfo.setAccountNonExpired(true);
            securityUserInfo.setAccountNonLocked(true);
            securityUserInfo.setCredentialsNonExpired(true);
            securityUserInfo.setEnabled(true);
            securityUserInfo.setExtMap(MapUtil.newHashMap());
            IPwdEncryptionService iPwdEncryptionService = SpringUtil.getBean(IPwdEncryptionService.class);
            String encrypt = iPwdEncryptionService.encrypt(password, securityUserInfo);
            securityUserInfo.setPassword(encrypt);
            return securityUserInfo;
        }
        return null;
    }
}
