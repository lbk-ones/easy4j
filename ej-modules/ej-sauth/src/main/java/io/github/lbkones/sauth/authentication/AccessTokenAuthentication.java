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

import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.base.properties.AccessToken;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.session.SessionStrategy;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AccessToken访问的方式
 * 以口令来鉴权
 * 后台要配置token 对应的用户名，用户中文名  格式 AccessToken.username.usernameCn
 *
 * @author bokun.li
 * @date 2025-11-14
 */
public class AccessTokenAuthentication extends UserNamePasswordAuthentication {


    private static final Map<String, ISecurityEasy4jUser> USER_MAP = new ConcurrentHashMap<>();

    @Override
    public String getName() {
        return AuthenticationType.AccessToken.name();
    }

    public ISecurityEasy4jUser getUserByAccessToken(String accessToken) {
        ISecurityEasy4jUser iSecurityEasy4jUser = USER_MAP.get(accessToken);
        if (null == iSecurityEasy4jUser) {
            synchronized (AccessTokenAuthentication.class) {
                if (USER_MAP.get(accessToken) == null) {
                    EjSysProperties ejSysProperties = Easy4j.getEjSysProperties();
                    List<AccessToken> configuredTokens = ejSysProperties.getSauth().getAccessTokens();
                    for (AccessToken configuredToken : configuredTokens) {
                        String token = configuredToken.getToken();
                        withToken(token);
                    }
                }
            }
        }
        return USER_MAP.get(accessToken);
    }

    private void withToken(String token) {
        if (StrUtil.startWith(token, "$")) {
            token = System.getenv(token.substring(1));
        }
        if (StrUtil.isBlank(token)) return;
        String[] split = token.split(StrUtil.escapeRegex("."));
        String accessToken_ = ListTs.get(split, 0);
        String userName = ListTs.get(split, 1);
        userName = StrUtil.blankToDefault(userName, DigestUtil.md5().digestHex(accessToken_));
        String userNameCn = ListTs.get(split, 2);
        userNameCn = StrUtil.blankToDefault(userNameCn, "未知");
        SecurityUser securityUser = new SecurityUser();
        securityUser.setAccessToken(accessToken_);
        securityUser.setUsername(userName);
        securityUser.setUsernameCn(userNameCn);
        String salt = RandomUtil.randomString(4);
        securityUser.setPwdSalt(salt);
        securityUser.setCreateTime(new Date());
        securityUser.setAccountNonExpired(true);
        securityUser.setAccountNonLocked(true);
        securityUser.setCredentialsNonExpired(true);
        securityUser.setEnabled(true);
        securityUser.setExtMap(MapUtil.newHashMap());
        IPwdEncryptionService iPwdEncryptionService = SpringUtil.getBean(IPwdEncryptionService.class);
        String encrypt = iPwdEncryptionService.encrypt(accessToken_, securityUser);
        securityUser.setPassword(encrypt);
        USER_MAP.putIfAbsent(accessToken_, securityUser);
    }

    @Override
    public ISecurityEasy4jUser queryUser(AuthenticationContext context) {
        ISecurityEasy4jUser reqUser = context.getReqUser();
        String accessToken = reqUser.getAccessToken();
        ISecurityEasy4jUser iSecurityEasy4jUser = getUserByAccessToken(accessToken);
        if (null == iSecurityEasy4jUser) {
            context.setErrorCode(BusCode.A00037);
            return null;
        }
        String username = iSecurityEasy4jUser.getUsername();
        if (StrUtil.isBlank(username)) {
            context.setErrorCode(BusCode.A00063);
            return null;
        }
        reqUser.setUsername(username);
        reqUser.setPassword(accessToken);
        // 从数据库去捞一下 万一捞到了呢
        ISecurityEasy4jUser byUserName = LoadUserApi.getByUserName(reqUser);
        if (byUserName != null) {
            // 这里需要强行跳过密码认证 这样可以强行跳过的呢
            byUserName.setPassword(iSecurityEasy4jUser.getPassword());
            byUserName.setPwdSalt(iSecurityEasy4jUser.getPwdSalt());
            iSecurityEasy4jUser = byUserName;
        }
        context.setDbUser(iSecurityEasy4jUser);
        syncReqUser(context, iSecurityEasy4jUser);
        SessionStrategy sessionStrategy = getSessionStrategy();
        ISecurityEasy4jSession session = sessionStrategy.getSessionByUserName(username);
        context.setDbSession(session);

        return iSecurityEasy4jUser;
    }

    @Override
    public ISecurityEasy4jSession querySession(AuthenticationContext context) {
        return context.getDbSession();
    }
}
