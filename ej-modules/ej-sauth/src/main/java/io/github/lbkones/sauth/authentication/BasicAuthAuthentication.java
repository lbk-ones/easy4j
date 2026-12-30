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
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.webmvc.WebContextUtil;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.session.SessionStrategy;
import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Basic 认证方式 用于登录
 *
 * @author bokun.li
 * @date 2025-07-27
 */
public class BasicAuthAuthentication extends AbstractAuthenticationCore {


    @Override
    public String getName() {
        return AuthenticationType.Basic.name();
    }

    @Override
    public ISecurityEasy4jSession querySession(AuthenticationContext context) {
        return context.getDbSession();
    }

    /**
     * 解析 Basic 凭据并加载用户。在非租户模式下补查现有会话，供重复登录策略使用。
     *
     * @param context 当前认证上下文，凭据格式错误时写入错误码
     * @return 匹配的用户，凭据无效或用户不存在时返回空
     */
    @Override
    public ISecurityEasy4jUser queryUser(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        HttpServletRequest servletRequest = WebContextUtil.getRequest();
        String basicToken = servletRequest.getHeader(SysConstant.AUTHORIZATION);
        if (basicToken == null || !basicToken.startsWith("Basic ")) {
            context.setErrorCode(BusCode.A00034);
            return null;
        }
        String credentials;
        try {
            byte[] decoded = Base64.getDecoder().decode(basicToken.substring("Basic ".length()));
            credentials = new String(decoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalid) {
            context.setErrorCode(BusCode.A00034);
            return null;
        }
        final String[] values = credentials.split(":", 2);
        if (values.length != 2) {
            context.setErrorCode(BusCode.A00034);
            return null;
        }
        String username = values[0];
        reqUser.setUsername(username);
        String password = values[1];
        reqUser.setPassword(password);
        ISecurityEasy4jUser byUserName = LoadUserApi.getByUserName(reqUser);
        syncReqUser(context, byUserName);
        context.setDbUser(byUserName);

        ISecurityEasy4jSession dbSession = context.getDbSession();
        if (dbSession == null && !Easy4j.getSauthProperties().isRbacEnabled()) {
            SessionStrategy sessionStrategy = getSessionStrategy();
            SecuritySession session = sessionStrategy.getSessionByUserName(username);
            context.setDbSession(session);
        }
        return byUserName;
    }

    @Override
    public void verifyPre(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        ISecurityEasy4jUser dbUser = context.getDbUser();
        // verify user enable
        if (checkUserIsNotEnable(dbUser, context)) {
            return;
        }
        // verify http method
        HttpServletRequest servletRequest = WebContextUtil.getRequest();
        String method = servletRequest.getMethod();
        if (!"post".equalsIgnoreCase(method)) {
            context.setErrorCode(BusCode.A00030);
            return;
        }
        String password = reqUser.getPassword();
        if (StrUtil.isBlank(password)) {
            context.setErrorCode(BusCode.A00032);
            return;
        }
        String password1 = dbUser.getPassword();
        if (StrUtil.isBlank(password1)) {
            context.setErrorCode(BusCode.A00032);
        }
    }

    /**
     * 先验证当前请求的凭证，避免复用会话时绕过密码校验。
     *
     * @param context 持有本次请求及已加载账号的认证上下文
     */
    @Override
    public void verify(AuthenticationContext context) {
        ISecurityEasy4jUser dbUser = context.getDbUser();
        ISecurityEasy4jUser reqUser = context.getReqUser();

        String encrypt = getPwdEncryptionService().encrypt(reqUser.getPassword(), dbUser);
        if (!StrUtil.equals(encrypt, dbUser.getPassword())) {
            context.setErrorCode(BusCode.A00033);
            return;
        }
        checkRepeatSession(context);
    }
}
