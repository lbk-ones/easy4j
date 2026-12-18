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
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.session.SessionStrategy;

/**
 * sha-token认证方式 用于权限拦截
 * 这个 ShaToken其实就是给前端的那个Token 他可能是短的也可能是长的
 *
 * @author bokun.li
 * @date 2025-07-27
 */
public class ShaTokenAuthentication extends AbstractAuthenticationCore {


    @Override
    public String getName() {
        return AuthenticationType.ShaToken.name();
    }

    @Override
    public ISecurityEasy4jUser queryUser(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        String shaToken = reqUser.getShaToken();
        if (StrUtil.isBlank(shaToken)) {
            context.setErrorCode(BusCode.A00005);
            return null;
        }
        ISecurityEasy4jSession session = context.getDbSession();
        context.setDbSession(session);
        if (null != session) {
            // 从会话中取出租户ID放到用户请求信息中去
            reqUser.setTenantId(session.getTenantId());
            String userName = session.getUsername();
            reqUser.setUsername(userName);
            ISecurityEasy4jUser byUserName = LoadUserApi.getByUserName(reqUser);
            if (null == byUserName) {
                context.setErrorCode(BusCode.A00037);
            }else{
                byUserName.setTenantId(session.getTenantId());
                byUserName.setShaToken(shaToken);
            }
            context.setDbUser(byUserName);
            return byUserName;
        } else {
            context.setErrorCode(BusCode.A00035);
        }
        return null;
    }

    @Override
    public ISecurityEasy4jSession querySession(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        String shaToken = reqUser.getShaToken();
        ISecurityEasy4jSession dbSession = context.getDbSession();
        if (StrUtil.isBlank(shaToken)) {
            context.setErrorCode(BusCode.A00005);
            return null;
        }
        if (null == dbSession) {
            SessionStrategy sessionStrategy = getSessionStrategy();
            SecuritySession session = sessionStrategy.getSession(shaToken);
            dbSession = session;
            context.setDbSession(session);
        }
        return dbSession;
    }

    @Override
    public void verifyPre(AuthenticationContext context) {
        ISecurityEasy4jUser dbUser = context.getDbUser();
        if (null == dbUser) {
            context.setErrorCode(BusCode.A00037);
            return;
        }
        ISecurityEasy4jSession dbSession = context.getDbSession();
        if (null == dbSession) {
            context.setErrorCode(BusCode.A00034);
        }

    }

    @Override
    public void verify(AuthenticationContext context) {
        ISecurityEasy4jUser dbUser = context.getDbUser();
        // verify user enable
        if (checkUserIsNotEnable(dbUser, context)) {
            return;
        }
        ISecurityEasy4jSession dbSession = context.getDbSession();
        checkSessionIsValid(dbSession, context);
    }

    @Override
    public void refreshSession(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        String shaToken = reqUser.getShaToken();
        SessionStrategy sessionStrategy = getSessionStrategy();
        SecuritySession securitySession = sessionStrategy.refreshSession(shaToken, null, null);
        if (securitySession == null) context.setErrorCode(BusCode.A00035);
        context.setDbSession(securitySession);
    }
}
