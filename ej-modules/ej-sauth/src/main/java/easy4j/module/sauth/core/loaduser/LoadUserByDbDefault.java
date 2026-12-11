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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.dbaccess.orm.conditions.FWhereBuild;
import easy4j.infra.dbaccess.orm.conditions.IFWhereBuild;
import easy4j.module.sauth.domain.ISecurityEasy4jUser;
import easy4j.module.sauth.domain.SecurityUser;
import easy4j.module.sauth.encryption.IPwdEncryptionService;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.InitializingBean;

import java.util.List;

/**
 * 从数据库中获取用户信息，默认实现（如果默认实现但是默认没有建表则报错，提示设置EASY4J_SIMPLE_AUTH_USER_IMPL_TYPE=default）
 * 有几种情况：
 * 1、当前服务没有使用系统默认的用户信息表
 * 2、当前服务使用的是业务系统自己的用户信息表
 *
 * @author bokun.li
 * @date 2025-07-26
 */
public class LoadUserByDbDefault implements LoadUserByDb, InitializingBean {

    ISecurityEasy4jUser simpleUser;


    @Resource
    IDBAccess idbAccess;


    @Resource
    IPwdEncryptionService encryptionService;


    @Override
    public void afterPropertiesSet() throws Exception {
        simpleUser = LoadUserApi.getSimpleUser();
    }

    @Override
    public boolean select() {

        // 如果配置了查询外部用户信息的bean那么就说明要走外部逻辑,不走内部默认逻辑（内部默认逻辑需要建表）
        boolean authEnable = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_ENABLE, boolean.class);
        // 用户信息的实现必须是 default才能走这个类进行查询
        String implType = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_USER_IMPL_TYPE);
        // 只有服务端才能使用这个类查询
        boolean isServer = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_IS_SERVER, boolean.class);
        boolean equals1 = StrUtil.equals(SP.DEFAULT, implType);
        if (!equals1) {
            return false;
            //throw new IllegalArgumentException(LogUtil.compact("the 【" + SysConstant.EASY4J_SIMPLE_AUTH_USER_IMPL_TYPE + "】 should be " + SP.DEFAULT));
        }
        return authEnable && isServer;
    }

    @Override
    public ISecurityEasy4jUser loadUserByUserName(ISecurityEasy4jUser username) {

        if (null != simpleUser) {
            if (StrUtil.equals(simpleUser.getUsername(), username.getUsername())) {
                return simpleUser;
            }
        }

        IFWhereBuild<SecurityUser> equal = FWhereBuild.get(SecurityUser.class).eq(SecurityUser::getUsername, username.getUsername());
        List<SecurityUser> securityUsers = idbAccess.query(equal, SecurityUser.class);
        if (ListTs.isNotEmpty(securityUsers)) {
            return securityUsers.get(0);
        }
        return null;
    }
}
