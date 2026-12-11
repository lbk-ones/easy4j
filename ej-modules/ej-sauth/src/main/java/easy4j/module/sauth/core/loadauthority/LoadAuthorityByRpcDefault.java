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
import com.fasterxml.jackson.core.type.TypeReference;
import easy4j.infra.common.header.CheckUtils;
import easy4j.infra.common.header.EasyResult;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.context.api.sca.NacosInvokeDto;
import easy4j.module.sauth.config.Config;
import easy4j.module.sauth.context.SecurityContext;
import easy4j.module.sauth.core.NacosInvokerApi;
import easy4j.module.sauth.domain.SecurityAuthority;
import jakarta.annotation.Resource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class LoadAuthorityByRpcDefault implements LoadAuthorityByRpc {

    public static final String LOAD_URL = "/sauth/loadSecurityAuthoritiesByUsername";

    @Resource
    SecurityContext securityContext;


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
            EasyResult<List<SecurityAuthority>> object = JacksonUtil.toObject(res, new TypeReference<EasyResult<List<SecurityAuthority>>>() {
            });
            CheckUtils.checkRpcRes(object);
            List<SecurityAuthority> data = object.getData();
            if(ListTs.isNotEmpty(data)){
                HashSet<SecurityAuthority> securityAuthorities = new HashSet<>(data);
                securityContext.setAuthority(userName, securityAuthorities);
                return securityAuthorities;
            }
        }
        return new HashSet<>();
    }


}
