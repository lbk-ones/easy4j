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
package io.github.lbkones.sauth.core.loaduser;

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.IFWhereBuild;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecurityUser;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.InitializingBean;

import java.util.List;

/**
 * 从内置用户表或固定账号加载用户。应用提供外部加载器时不注册此实现。
 *
 * @author bokun.li
 * @date 2025-07-26
 */
public class LoadUserByDbDefault implements LoadUserByDb, InitializingBean {

    ISecurityEasy4jUser simpleUser;


    @Resource
    IDBAccess idbAccess;


    /**
     * 固定账号仅用于未启用租户授权的本地服务。
     */
    @Override
    public void afterPropertiesSet() {
        if (!Easy4j.getEjSysProperties().getSauth().isRbacEnabled()) {
            simpleUser = LoadUserApi.getSimpleUser();
        }
    }

    /**
     * 检查是否启用服务端默认用户表。
     *
     * @return 同时满足认证、服务端和默认用户实现时启用
     */
    @Override
    public boolean select() {
        var settings = Easy4j.getEjSysProperties().getSauth();
        return settings.isEnabled() && settings.isServer()
                && SP.DEFAULT.equals(settings.getUserImplType());
    }

    /**
     * 根据账号获取请求独占的用户对象，避免不同请求共享令牌和租户字段。
     *
     * @param username 包含登录账号的请求
     * @return 唯一且未删除的用户，缺失时返回空
     */
    @Override
    public ISecurityEasy4jUser loadUserByUserName(ISecurityEasy4jUser username) {
        if (simpleUser != null && StrUtil.equals(simpleUser.getUsername(), username.getUsername())) {
            var copy = new SecurityUser();
            BeanUtil.copyProperties(simpleUser, copy);
            return copy;
        }
        IFWhereBuild<SecurityUser> equal = FWhereBuild.get(SecurityUser.class).eq(SecurityUser::getUsername, username.getUsername());
        List<SecurityUser> securityUsers = idbAccess.query(equal, SecurityUser.class);
        if (securityUsers.size() == 1 && !Integer.valueOf(1).equals(securityUsers.get(0).getIsDeleted())) {
            return securityUsers.get(0);
        }
        return null;
    }
}
