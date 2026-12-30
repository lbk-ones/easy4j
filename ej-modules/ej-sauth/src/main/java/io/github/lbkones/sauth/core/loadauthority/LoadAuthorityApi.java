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
package io.github.lbkones.sauth.core.loadauthority;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.sauth.domain.SecurityAuthority;

import java.util.HashSet;
import java.util.Set;

/**
 * 根据当前应用的认证角色选择本地或远程权限加载器。
 * 可复用加载器引用，每次查询重新判断启用状态和服务端角色。
 *
 * @author bokun.li
 * @date 2025-07-26
 */
public class LoadAuthorityApi {
    public static final String rpcBeanName = "loadAuthorityByRpc";

    private static LoadAuthorityByDb loadAuthorityByDb;


    private static final class LoadAuthorityByRpcHolder {
        static final LoadAuthorityByRpc loadAuthorityByRpc = SpringUtil.getBean(rpcBeanName, LoadAuthorityByRpc.class);
    }

    public static LoadAuthorityByDb getLoadAuthorityByDb() {
        try {
            if (loadAuthorityByDb == null) {
                loadAuthorityByDb = SpringUtil.getBean(LoadAuthorityByDb.class);
            }
            return loadAuthorityByDb;
        } catch (Exception ignored) {

        }
        return null;
    }

    /**
     * 使用本次查询的认证配置选择权限来源，避免两次读取跨越配置刷新。
     *
     * @return 服务端使用本地加载器，客户端使用远程加载器，未启用认证时返回空
     */
    private static LoadAuthorityBy autoGetQuery() {
        var settings = Easy4j.getSauthProperties();
        if (!settings.isEnabled()) return null;
        if (settings.isServer()) {
            return getLoadAuthorityByDb();
        } else {
            return LoadAuthorityByRpcHolder.loadAuthorityByRpc;
        }
    }

    // auto select query method
    public static Set<SecurityAuthority> getAuthorityList(String userName) {
        LoadAuthorityBy authorityBy = autoGetQuery();
        if (StrUtil.isNotBlank(userName) && null != authorityBy) {
            Set<SecurityAuthority> securityAuthorities = authorityBy.loadSecurityAuthoritiesByUsername(userName);
            if (ListTs.isNotEmpty(securityAuthorities)) {
                return securityAuthorities;
            }
        }
        return new HashSet<>();
    }

    // directly use db query
    public static Set<SecurityAuthority> getAuthorityListByDb(String userName) {
        LoadAuthorityBy authorityBy = getLoadAuthorityByDb();
        if (StrUtil.isNotBlank(userName) && null != authorityBy) {
            Set<SecurityAuthority> securityAuthorities = authorityBy.loadSecurityAuthoritiesByUsername(userName);
            if (ListTs.isNotEmpty(securityAuthorities)) {
                return securityAuthorities;
            }
        }
        return new HashSet<>();
    }
}
