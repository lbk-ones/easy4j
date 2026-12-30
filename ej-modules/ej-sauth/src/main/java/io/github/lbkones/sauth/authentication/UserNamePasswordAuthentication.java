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

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.session.SessionStrategy;

/**
 * 用户名和密码的认证方式
 *
 * @author bokun.li
 * @date 2025-07-27
 */
public class UserNamePasswordAuthentication extends AbstractAuthenticationCore {


    @Override
    public String getName() {
        return AuthenticationType.UserNamePassword.name();
    }

    // 这个时候是查不到租户ID的 所以这个时候dbUser的tenantId是空的
    @Override
    public ISecurityEasy4jUser queryUser(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        if (StrUtil.isBlank(reqUser.getPassword())) {
            context.setErrorCode(BusCode.A00032);
            return null;
        }
        String username = reqUser.getUsername();
        if (StrUtil.isBlank(username)) {
            context.setErrorCode(wrapException(BusCode.A00004, "username"));
            return null;
        }
        ISecurityEasy4jUser byUserName = LoadUserApi.getByUserName(reqUser);
        context.setDbUser(byUserName);
        if (null == byUserName) {
            context.setErrorCode(BusCode.A00037);
        }else{
            syncReqUser(context,byUserName);
        }
        return byUserName;
    }

    /**
     * 非租户模式按用户名查找已有会话并回填认证上下文。
     * 租户模式由后续流程在核验租户归属后处理会话。
     *
     * @param context 当前登录请求的上下文
     * @return 已有会话，未命中或启用租户模式时返回空
     */
    @Override
    public ISecurityEasy4jSession querySession(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        String username = reqUser.getUsername();
        if (Easy4j.getSauthProperties().isRbacEnabled()) {
            return null;
        }
        SessionStrategy sessionStrategy = getSessionStrategy();
        ISecurityEasy4jSession session = sessionStrategy.getSessionByUserName(username);
        context.setDbSession(session);
        return session;
    }



    @Override
    public void verifyPre(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        // verify user enable
        if (checkUserIsNotEnable(context.getDbUser(), context)) {
            return;
        }
        verifyPre(reqUser);
        context.setErrorCode(reqUser.getErrorCode());
    }

    @Override
    public void verify(AuthenticationContext context) {
        String pwd = context.getReqUser().getPassword();
        ISecurityEasy4jUser dbUser = context.getDbUser();
        String encryptPwd = getPwdEncryptionService().encrypt(pwd, dbUser);
        if (!StrUtil.equals(encryptPwd, dbUser.getPassword())) {
            context.setErrorCode(BusCode.A00033);
            return;
        }
        checkRepeatSession(context);
    }


    public void verifyPre(ISecurityEasy4jUser user) {
        if (null == user) {
            user = new SecurityUser();
            user.setErrorCode(BusCode.A00004 + ",user");
            return;
        }
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet
                && !"post".equalsIgnoreCase(servlet.getRequest().getMethod())) {
            user.setErrorCode(BusCode.A00030);
            return;
        }
        String username = user.getUsername();
        String password = user.getPassword();
        if (StrUtil.isBlank(username)) {
            user.setErrorCode(BusCode.A00031);
            return;
        }
        if (StrUtil.isBlank(password)) {
            user.setErrorCode(BusCode.A00032);
        }
    }
}
