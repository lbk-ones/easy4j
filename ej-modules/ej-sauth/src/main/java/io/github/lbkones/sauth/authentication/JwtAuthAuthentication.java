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

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;
import java.util.Map;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecuritySession;

/**
 * Jwt 认证方式 用于拦截器 和登录 两者并用
 * 如果是登录认证那么还是要传入用户名和密码相关
 * 如果是拦截器那么会从jwt里面解析出用户名
 *
 * @author bokun.li
 * @date 2025-07-27
 */
public class JwtAuthAuthentication extends UserNamePasswordAuthentication {


    @Override
    public String getName() {
        return AuthenticationType.Jwt.name();
    }

    public String getJwtToken(AuthenticationContext context){
        ISecurityEasy4jUser reqUser = context.getReqUser();
        return reqUser.getShaToken();
    }

    @Override
    public ISecurityEasy4jSession querySession(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        AuthenticationScopeType scope = reqUser.getScope();
        if (scope == AuthenticationScopeType.Authentication) {
            return super.querySession(context);
        } else {
            // parse jwt token
            String jwtToken = getJwtToken(context);
            if (StrUtil.isBlank(jwtToken)) {
                context.setErrorCode(BusCode.A00034);
                return null;
            }
            Map<String, Object> payload = JWTUtils.readVerifiedClaims(jwtToken);
            if (payload.isEmpty()) {
                context.setErrorCode(BusCode.A00034);
                return null;
            }
            String userName = Convert.toStr(payload.get(JWTUtils.JWT_USER_NAME_KEY));
            String userNameCn = Convert.toStr(payload.get(JWTUtils.JWT_USER_NAME_CN_KEY));
            reqUser.setUsername(userName);
            reqUser.setUsernameCn(StrUtil.blankToDefault(userNameCn, userName));

            String username = reqUser.getUsername();
            if (StrUtil.isBlank(username)) {
                context.setErrorCode(BusCode.A00063);
                return null;
            }
            SecuritySession sessionByUserName = getSessionStrategy().getSessionByJwt(username, jwtToken);
            if (sessionByUserName == null) {
                context.setErrorCode(BusCode.A00034);
                return null;
            }
            context.setDbSession(sessionByUserName);
            return sessionByUserName;
        }
    }

    @Override
    public ISecurityEasy4jUser queryUser(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        AuthenticationScopeType scope = reqUser.getScope();
        if (scope == AuthenticationScopeType.Authentication) {
            return super.queryUser(context);
        } else {
            //String username = reqUser.getUsername();
            ISecurityEasy4jUser byUserName = LoadUserApi.getByUserName(reqUser);
            if (checkUserIsNotEnable(byUserName,context)) {
               return null;
            }
            syncReqUser(context, byUserName);
            context.setDbUser(byUserName);
            return byUserName;
        }
    }

    @Override
    public void verifyPre(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        AuthenticationScopeType scope = reqUser.getScope();
        if (scope == AuthenticationScopeType.Authentication) {
            super.verifyPre(context);
        } else {
            // interceptor
            // check user exists
            ISecurityEasy4jUser dbUser = context.getDbUser();
            if (checkUserIsNotEnable(dbUser, context)) {
                return;
            }
            String shaToken = getJwtToken(context);
            // verify
            if (!JWTUtils.verify(shaToken,null)) {
                context.setErrorCode(BusCode.A00034);
                return;
            }
            // check session
            ISecurityEasy4jSession dbSession = context.getDbSession();
            checkSessionIsValid(dbSession, context);
        }
    }

    @Override
    public void verify(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        AuthenticationScopeType scope = reqUser.getScope();
        if (scope == AuthenticationScopeType.Authentication) {
            super.verify(context);
        }
    }

    @Override
    public OnlineUserInfo genOnlineUserInfo(AuthenticationContext context) {
        OnlineUserInfo onlineUserInfo = super.genOnlineUserInfo(context);
        ISecurityEasy4jUser user = onlineUserInfo.getUser();
        ISecurityEasy4jSession session = onlineUserInfo.getSession();
        String jwtToken = session.getRealToken();
        // 返回jwtToken
        user.setShaToken(jwtToken);
        return onlineUserInfo;
    }
}
