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
package io.github.lbkones.sauth.authentication;

import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;

import java.util.List;
import java.util.Map;

/**
 * 认证器工厂
 *
 * @author bokun.li
 * @date 2025-07-27
 */
public class AuthenticationFactory {

    public static final String USERNAME_PASSWORD = "username";


    private static final Map<String, AuthenticationCore> authenticationMap = MapUtil.newConcurrentMap();

    /**
     * 设置默认认证器，同时通过SPI加载默认扩展认证器
     */
    static {
        UserNamePasswordAuthentication userNamePasswordAuthentication = new UserNamePasswordAuthentication();
        CaptchaAuthentication emailCodeAuthentication = new CaptchaAuthentication();
        ShaTokenAuthentication shaTokenAuthentication = new ShaTokenAuthentication();
        BasicAuthAuthentication basicAuthAuthentication = new BasicAuthAuthentication();
        SimpleUserAuthentication simpleUserAuthentication = new SimpleUserAuthentication();
        JwtAuthAuthentication jwtAuthAuthentication = new JwtAuthAuthentication();
        OtherAuthentication otherAuthentication = new OtherAuthentication();
        BearerTokenAuthentication bearerTokenAuthentication = new BearerTokenAuthentication();
        BearerJwtTokenAuthAuthentication bearerJwtTokenAuthAuthentication = new BearerJwtTokenAuthAuthentication();
        AccessTokenAuthentication accessTokenAuthentication = new AccessTokenAuthentication();
        authenticationMap.put(userNamePasswordAuthentication.getName(), userNamePasswordAuthentication);
        authenticationMap.put(shaTokenAuthentication.getName(), shaTokenAuthentication);
        authenticationMap.put(basicAuthAuthentication.getName(), basicAuthAuthentication);
        authenticationMap.put(jwtAuthAuthentication.getName(), jwtAuthAuthentication);
        authenticationMap.put(simpleUserAuthentication.getName(), simpleUserAuthentication);
        authenticationMap.put(otherAuthentication.getName(), otherAuthentication);
        authenticationMap.put(bearerTokenAuthentication.getName(), bearerTokenAuthentication);
        authenticationMap.put(bearerJwtTokenAuthAuthentication.getName(), bearerJwtTokenAuthAuthentication);
        authenticationMap.put(accessTokenAuthentication.getName(), accessTokenAuthentication);
        authenticationMap.put(emailCodeAuthentication.getName(), emailCodeAuthentication);
        List<AuthenticationCore> load = ServiceLoaderUtil.loadList(AuthenticationCore.class);
        for (AuthenticationCore authenticationCore : load) {
            String name = authenticationCore.getName();
            if (StrUtil.isNotBlank(name)) {
                authenticationMap.put(name, authenticationCore);
            }
        }
    }

    /**
     * 按名称并发注册共享认证器，保留已经注册的同名实现。
     *
     * @param name 认证方式名称
     * @param core 无请求级可变字段的线程安全认证器
     */
    public static void register(String name, AuthenticationCore core) {
        authenticationMap.putIfAbsent(name, core);
    }

    /**
     * 通过类型名获取认证器
     *
     * @param type 认证方式的精确名称
     * @return 已注册的共享认证器
     */
    public static AuthenticationCore get(String type) {
        AuthenticationCore authenticationCore = type == null ? null : authenticationMap.get(type);
        if (authenticationCore == null) {
            throw EasyException.wrap(BusCode.A00047, type);
        }
        return authenticationCore;
    }


    /**
     * 获取上下文
     *
     * @param reqUser 传过来的用户信息
     * @return
     */
    public static AuthenticationContext ctx(ISecurityEasy4jUser reqUser) {
        AuthenticationContext authenticationContext = new AuthenticationContext();
        authenticationContext.setReqUser(reqUser);
        return authenticationContext;
    }


}
