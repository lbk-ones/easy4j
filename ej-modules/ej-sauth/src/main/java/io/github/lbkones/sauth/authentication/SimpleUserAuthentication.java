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

import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;

/**
 * 仅使用固定账号的用户名和密码进行认证，不接受用户表中的其他账号。
 *
 * @author bokun.li
 * @date 2025-07-27
 */
public class SimpleUserAuthentication extends UserNamePasswordAuthentication {


    @Override
    public String getName() {
        return AuthenticationType.Simple.name();
    }

    /**
     * 按请求中的账号选择固定用户，将匹配结果写入本次认证上下文。
     *
     * @param context 本次用户名和密码认证的上下文
     * @return 对应的固定账号，未命中时记录认证错误并返回空
     */
    @Override
    public ISecurityEasy4jUser queryUser(AuthenticationContext context) {
        ISecurityEasy4jUser simpleUser = LoadUserApi.getSimpleUser(context.getReqUser());
        if (null == simpleUser) {
            context.setErrorCode(BusCode.A00037);
            return null;
        }
        context.setDbUser(simpleUser);
        syncReqUser(context, simpleUser);
        return simpleUser;
    }


}
