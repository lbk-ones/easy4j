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
import tools.jackson.core.type.TypeReference;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.api.sca.NacosInvokeDto;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.core.NacosInvokerApi;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import jakarta.annotation.Resource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 原有 Nacos 客户端的 HTTP 权限查询实现，权限按请求缓存。
 */
public class LoadAuthorityByRpcDefault implements LoadAuthorityByRpc {

    public static final String LOAD_URL = "/sauth/loadSecurityAuthoritiesByUsername";

    @Resource
    SecurityContext securityContext;


    /**
     * 请求内重复读取时保留已经取得的权限集。
     *
     * @param userName 经过验证的账号
     * @return 当前请求对应的授权，缺少授权时返回空集合
     */
    @Override
    public Set<SecurityAuthority> loadSecurityAuthoritiesByUsername(String userName) {
        Set<SecurityAuthority> authority = securityContext.getAuthority(userName);
        if (null == authority) {
            NacosInvokeDto build = NacosInvokeDto.builder()
                    .group(SysConstant.NACOS_AUTH_GROUP)
                    .serverName(Config.AUTH_SERVER_NAME)
                    .path(LOAD_URL + SP.SLASH + userName)
                    .build();
            String res = NacosInvokerApi.getEasy4jNacosInvokerApi().get(build);
            List<SecurityAuthority> data = NacosInvokerApi.readData(res, new TypeReference<List<SecurityAuthority>>() {});
            if(ListTs.isNotEmpty(data)){
                HashSet<SecurityAuthority> securityAuthorities = new HashSet<>(data);
                securityContext.setAuthority(userName, securityAuthorities);
                return securityAuthorities;
            }
        }
        return authority == null ? new HashSet<>() : authority;
    }


}
