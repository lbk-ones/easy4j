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

import tools.jackson.core.type.TypeReference;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.api.sca.NacosInvokeDto;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.core.NacosInvokerApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecurityUser;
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


    /**
     * 每次选择用户来源时重新判断本应用的认证角色。
     *
     * @return 认证已启用且本应用为客户端时为真
     */
    @Override
    public boolean select() {
        var settings = Easy4j.getSauthProperties();
        return settings.isEnabled() && !settings.isServer();
    }

    @Resource
    SecurityContext securityContext;

    String serverName;


    /**
     * 在容器初始化时为认证客户端保存远程服务名，服务端无需远程调用。
     *
     * @throws Exception 认证配置读取失败时由容器中止初始化
     */
    @Override
    public void afterPropertiesSet() throws Exception {
        if (!Easy4j.getSauthProperties().isServer()) {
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
