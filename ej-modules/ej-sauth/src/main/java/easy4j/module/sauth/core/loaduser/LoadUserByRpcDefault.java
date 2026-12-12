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

import com.fasterxml.jackson.core.type.TypeReference;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.context.api.sca.NacosInvokeDto;
import easy4j.module.sauth.config.Config;
import easy4j.module.sauth.context.SecurityContext;
import easy4j.module.sauth.core.NacosInvokerApi;
import easy4j.module.sauth.domain.ISecurityEasy4jUser;
import easy4j.module.sauth.domain.SecurityUser;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.InitializingBean;

/**
 * 原有 Nacos 客户端通过内部 HTTP 接口查询用户，复用当前请求的用户缓存。
 *
 * @author bokun.li
 * @date 2025-07-26
 */
public class LoadUserByRpcDefault implements LoadUserByRpc, InitializingBean {
    public static final String LOAD_USER_BY_USER_NAME = "/sauth/loadUserByUserName";
    public static final String LOAD_USER_BY_USER_ID = "/sauth/loadUserByUserId";


    @Override
    public boolean select() {
        var settings = Easy4j.getEjSysProperties().getSauth();
        return settings.isEnabled() && !settings.isServer();
    }

    @Resource
    SecurityContext securityContext;

    String serverName;


    @Override
    public void afterPropertiesSet() throws Exception {

        if (!Easy4j.getEjSysProperties().getSauth().isServer()) {
            serverName = Config.AUTH_SERVER_NAME;
        }
    }


    /**
     * 首次查询直接返回远程结果，后续查询读取同一请求内的缓存。
     *
     * @param username 含登录账号的查询条件
     * @return 远程账号，不存在时为空
     */
    @Override
    public ISecurityEasy4jUser loadUserByUserName(ISecurityEasy4jUser username) {
        ISecurityEasy4jUser user = securityContext.getUser(username.getUsername());
        if (user == null) {
            NacosInvokeDto build = NacosInvokeDto.builder()
                    .group(SysConstant.NACOS_AUTH_GROUP)
                    .serverName(serverName)
                    .path(LOAD_USER_BY_USER_NAME)
                    .body(username)
                    .isJson(true)
                    .build();
            String res = NacosInvokerApi.getEasy4jNacosInvokerApi().post(build);
            user = NacosInvokerApi.readData(res, new TypeReference<SecurityUser>() {});
            securityContext.setUser(username.getUsername(), user);
        }
        return user;
    }
}
