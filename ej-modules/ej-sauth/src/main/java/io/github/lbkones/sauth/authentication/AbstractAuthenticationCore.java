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

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.BeanUtil.CopyOptions;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.webmvc.CookieUtil;
import io.github.lbkones.webmvc.WebContextUtil;
import io.github.lbkones.sauth.authentication.repeat.RepeatAuthentication;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.domain.*;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.filter.Easy4jSecurityFilterInterceptor;
import io.github.lbkones.sauth.session.SessionStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 为各认证方式提供会话绑定、凭据检查及身份构造逻辑。
 * 请求状态由调用方的认证上下文持有，跨请求复用认证器时重新读取应用配置。
 */
public abstract class AbstractAuthenticationCore implements AuthenticationCore {

    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    public SessionStrategy getSessionStrategy() {
        return SpringUtil.getBean(SessionStrategy.class);
    }

    public SecurityContext getSecurityContext() {
        return SpringUtil.getBean(SecurityContext.class);
    }

    protected void bindCtx(ISecurityEasy4jSession init) {
        SecurityContext securityContext1 = getSecurityContext();
        securityContext1.setSession(init);
    }

    protected IPwdEncryptionService getPwdEncryptionService() {
        return SpringUtil.getBean(IPwdEncryptionService.class);
    }

    @Override
    public boolean checkUser(AuthenticationContext context) {
        return true;
    }

    /**
     * 将认证结果绑定到当前请求。仅普通 HTTP 登录按当前应用配置写入令牌 Cookie。
     *
     * @param context 已完成身份核验并装入会话的认证上下文
     */
    @Override
    public void bindSessionToCtx(AuthenticationContext context) {
        bindCtx(context.getDbSession());
        ISecurityEasy4jUser dbUser = context.getDbUser();
        if (dbUser != null) {
            Easy4jSecurityFilterInterceptor.bindUserCtx(dbUser);

            if (context.getReqUser() != null) {
                ISecurityEasy4jUser reqUser = context.getReqUser();
                Boolean openApiAuthenticationIs = reqUser.getOpenApiAuthenticationIs();
                /*
                 * RPC 工作线程没有浏览器响应，拦截器验证和开放接口也不写登录凭据。
                 * 仅在可能写入 Cookie 时绑定一次令牌设置。
                 */
                if (reqUser.getScope() == AuthenticationScopeType.Authentication && !openApiAuthenticationIs
                        && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes) {
                    var auth = Easy4j.getSauthProperties();
                    if (auth.isTokenUseCookie()) {
                        ISecurityEasy4jSession dbSession = context.getDbSession();
                        String token = StrUtil.blankToDefault(dbSession.getShaToken(), dbUser.getShaToken());
                        if (StrUtil.isNotBlank(token)) {
                            CookieUtil.setCookie(WebContextUtil.getResponse(), SysConstant.X_ACCESS_TOKEN, token,
                                    auth.getSessionExpireTimeSeconds(), auth.getTokenUseCookiePath(),
                                    auth.getTokenUseCookieDomain(), auth.isTokenUseCookieHttponly(),
                                    auth.isTokenUseCookieSecure(), auth.getTokenUseCookieSameSite());
                        } else {
                            logger.error("No token generation detected, skipping cookie writing");
                        }
                    }
                }
            }
        }


    }

    @Override
    public void refreshSession(AuthenticationContext context) {
        // not do something
    }


    @Override
    public OnlineUserInfo genOnlineUserInfo(AuthenticationContext context) {
        ISecurityEasy4jSession dbSession = context.getDbSession();
        ISecurityEasy4jUser dbUser = context.getDbUser();
        OnlineUserInfo onlineUserInfo = new OnlineUserInfo(dbSession, dbUser);
        onlineUserInfo.handlerAuthorityList(dbUser.getUsername());
        onlineUserInfo.handlerSession(dbUser.getUsername());
        ISecurityEasy4jUser reqUser = context.getReqUser();
        if (reqUser.getUsername() == null) {
            if (dbUser.getUsername() != null) {
                reqUser.setUsername(dbUser.getUsername());
            } else {
                reqUser.setUsername(dbSession.getUsername());
            }
        }
        onlineUserInfo.handlerUserInfo(reqUser);
        Set<SecurityAuthority> authorityList = onlineUserInfo.getAuthorityList();
        // user == dbUser
        ISecurityEasy4jUser user = onlineUserInfo.getUser();
        if (user != null) {
            /*
             * 角色与权限分别存储。即使授权被全部撤回，也要覆盖用户对象上的旧角色。
             */
            user.setRoleCodeList(authorityList.stream()
                    .filter(SecurityAuthority::isEnabled)
                    .map(SecurityAuthority::getRoleCode)
                    .filter(StrUtil::isNotBlank)
                    .distinct()
                    .toList());
            user.setShaToken(onlineUserInfo.getSession().getShaToken());
        }
        context.setOnlineUserInfo(onlineUserInfo);
        return onlineUserInfo;
    }


    String wrapException(String code, String... args) {
        EasyException wrap = EasyException.wrap(code, args);
        return wrap.getMessage();
    }

    public boolean checkUserIsNotEnable(ISecurityEasy4jUser dbUser, AuthenticationContext context) {
        if (null == dbUser) {
            context.setErrorCode(BusCode.A00037);
            return true;
        }
        boolean accountNonExpired = dbUser.isAccountNonExpired();
        boolean accountNonLocked = dbUser.isAccountNonLocked();
        boolean credentialsNonExpired = dbUser.isCredentialsNonExpired();
        boolean enabled = dbUser.isEnabled();
        if (!accountNonExpired) {
            context.setErrorCode(BusCode.A00052);
            return true;
        }
        if (!credentialsNonExpired) {
            context.setErrorCode(BusCode.A00054);
            return true;
        }
        if (!enabled) {
            context.setErrorCode(BusCode.A00055);
            return true;
        }
        if (!accountNonLocked) {
            context.setErrorCode(BusCode.A00053);
            return true;
        }
        return false;
    }

    public boolean checkSessionIsValid(ISecurityEasy4jSession dbSession, AuthenticationContext context) {
        if (null == dbSession || !dbSession.isValid()) {
            context.setErrorCode(BusCode.A00035);
            return false;
        }
        return true;
    }


    public boolean checkRepeatSession(AuthenticationContext authenticationContext) {
        return !RepeatAuthentication.check(authenticationContext);
    }

    public void syncReqUser(AuthenticationContext context, ISecurityEasy4jUser dbUser) {
        if (null != dbUser) {
            ISecurityEasy4jUser reqUser = context.getReqUser();
            if (null != reqUser) {
                SecurityUser securityUser = new SecurityUser();
                // 再全拷贝一下 防止污染 dbUser 因为这个值很有可能是从外部传过来的
                BeanUtil.copyProperties(dbUser, securityUser);
                // 反向拷贝一下 以外部传进来的值为优先 没有的从查出来用户信息里面兼容
                BeanUtil.copyProperties(reqUser, securityUser, new CopyOptions(true, true, Set.of()));
                // 重新拷贝给reqUser
                BeanUtil.copyProperties(securityUser, reqUser);
            }
        }
    }
}
