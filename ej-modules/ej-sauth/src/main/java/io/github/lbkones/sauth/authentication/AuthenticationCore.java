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

import io.github.lbkones.sauth.core.Easy4jSecurityService;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.OnlineUserInfo;

import java.util.function.Consumer;

/**
 * 认证器的认证流程
 * @see Easy4jSecurityService#authentication(ISecurityEasy4jUser, Consumer)
 * @author bokun.li
 * @date 2025-07-27
 */
public interface AuthenticationCore {

    /**
     * Authentication Type
     * 返回认证类型（相同的会覆盖）
     *
     * @author bokun.li
     * @date 2025-07-27
     */
    String getName();


    /**
     * 查询会话信息
     *
     * @param context
     * @return
     */
    ISecurityEasy4jSession querySession(AuthenticationContext context);

    /**
     * 查询用户信息
     *
     * @param context
     * @return
     */
    ISecurityEasy4jUser queryUser(AuthenticationContext context);



    /**
     * 预校验认证信息
     *
     * @param context
     */
    void verifyPre(AuthenticationContext context);

    /**
     * 认证
     *
     * @param context
     */
    void verify(AuthenticationContext context);

    /**
     * 检查当前用户是否已经失效 (黑白名单，是否过期，是否锁定，用户是否存在) 等等
     *
     * @param context
     * @return
     */
    boolean checkUser(AuthenticationContext context);

    /**
     * 刷新会话
     *
     * @param context
     */
    void refreshSession(AuthenticationContext context);

    /**
     * 在倒数第二步选择将会话信息绑定到web上下文给后续业务使用
     *
     * @param context
     */
    void bindSessionToCtx(AuthenticationContext context);

    /**
     * 生成用户信息
     *
     * @param context
     */
    OnlineUserInfo genOnlineUserInfo(AuthenticationContext context);

}
