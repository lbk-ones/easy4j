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
package easy4j.module.sauth.core.loadauthority;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.module.sauth.domain.SecurityAuthority;

import java.util.HashSet;
import java.util.Set;

/**
 * LoadAuthorityApi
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

    private static LoadAuthorityBy autoGetQuery(){
        boolean authEnable = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_ENABLE, boolean.class);
        if(!authEnable) return null;
        // only server query extra
        boolean isServer = Easy4j.getProperty(SysConstant.EASY4J_SIMPLE_AUTH_IS_SERVER, boolean.class);
        if(isServer){
            return getLoadAuthorityByDb();
        }else{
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
