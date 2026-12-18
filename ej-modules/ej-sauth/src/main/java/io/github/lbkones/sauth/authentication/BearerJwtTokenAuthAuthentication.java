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


import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;

/**
 * Bearer Token 方式 但是token是明确的JwtToken
 * Bearer JwtToken 认证方式 用于拦截器 和登录 两者并用
 * 如果是登录认证那么还是要传入用户名和密码相关
 * 如果是拦截器那么会从jwt里面解析出用户名，再反查用户信息
 *
 * @author bokun.li
 * @date 2025-11-14
 */
public class BearerJwtTokenAuthAuthentication extends JwtAuthAuthentication {


    @Override
    public String getName() {
        return AuthenticationType.BearerJwtToken.name();
    }

    @Override
    public String getJwtToken(AuthenticationContext context){
        ISecurityEasy4jUser reqUser = context.getReqUser();
        return parseBearerToken(reqUser.getShaToken(),context);
    }

    private String parseBearerToken(String bearerToken,AuthenticationContext context) {
        if (StrUtil.isBlank(bearerToken)) {
            context.setErrorCode(BusCode.A00064);
            return null;
        }
        if(!bearerToken.startsWith("Bearer ")){
            context.setErrorCode(BusCode.A00034);
            return null;
        }
        return bearerToken.substring("Bearer ".length());
    }

}
