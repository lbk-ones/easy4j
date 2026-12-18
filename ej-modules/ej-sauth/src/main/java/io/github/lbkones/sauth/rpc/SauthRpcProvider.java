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
package io.github.lbkones.sauth.rpc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.ThreadEasy4jContext;
import io.github.lbkones.sauth.authentication.AuthenticationScopeType;
import io.github.lbkones.sauth.authentication.AuthenticationType;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.sauth.session.SessionStrategy;
import io.github.lbkones.pure.text.StrUtil;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

/**
 * 认证服务端的业务实现。由宿主应用使用普通 RPC 服务注解导出实现子类。
 * 不自行注册服务、监听端口或持有请求状态，复用本地认证和会话策略。
 */
public class SauthRpcProvider implements SauthRpc {
    private final SecurityService security;
    private final SessionStrategy sessions;

    /**
     * 只允许本地认证服务端导出，防止客户端误注册后递归调用。
     *
     * @param security 服务端认证入口
     * @param sessions 本地会话存储
     */
    public SauthRpcProvider(SecurityService security, SessionStrategy sessions) {
        var settings = Easy4j.getEjSysProperties().getSauth();
        CheckUtils.checkTrue(!settings.isEnabled() || !settings.isServer(), "请在认证服务端导出 SauthRpc");
        this.security = security;
        this.sessions = sessions;
    }

    /**
     * 以密码方式登录，不接受调用方指定的权限或账户状态。
     *
     * @param username 登录名
     * @param password 登录密码
     * @param tenantId 请求的租户，可空
     * @param ip 来源地址，可空
     * @param userAgent 浏览器标识，可空
     * @param deviceId 设备编号，可空
     * @return 已核验身份或失败码
     */
    @Override
    public Identity login(String username, String password, Long tenantId, String ip, String userAgent, String deviceId) {
        var user = new SecurityUser();
        user.setUsername(username);
        user.setPassword(password);
        user.setTenantId(tenantId);
        user.setIp(ip);
        user.setUserAgent(StrUtil.subPre(userAgent, 512));
        user.setDeviceId(StrUtil.subPre(deviceId, 128));
        return authenticate(user);
    }

    /**
     * 根据令牌查找会话，租户仅从服务端已验证的会话取得。
     *
     * @param token 待验证的令牌
     * @param jwt 是否使用 JWT 验签
     * @return 当前身份及实时权限
     */
    @Override
    public Identity verify(String token, boolean jwt) {
        var user = new SecurityUser();
        user.setScope(AuthenticationScopeType.Interceptor);
        user.setAuthenticationType((jwt ? AuthenticationType.Jwt : AuthenticationType.ShaToken).name());
        user.setShaToken(token);
        return authenticate(user);
    }

    /**
     * 在独立请求范围内验证并按白名单复制字段。业务失败只返回错误码，
     * 数据库或网络异常继续交给 RPC 的异常处理链。
     *
     * @param input 本次调用独占的认证请求
     * @return 拒绝时不包含任何会话或身份字段
     */
    private Identity authenticate(SecurityUser input) {
        return ThreadEasy4jContext.isolated(() -> {
            try {
                return snapshot(security.authentication(input, null));
            } catch (EasyException denied) {
                var result = new Identity();
                String code = denied.getCode();
                result.setErrorCode(code != null && code.matches("A[0-9]+") ? code : BusCode.A00051);
                return result;
            }
        });
    }

    /**
     * 从当前已核验的会话产生跨服务身份，供 ej-rpc 与 Nacos 的 HTTP 入口共用。
     * 仅复制公开身份、访问令牌和有效权限，原始签名、密码及盐留在认证服务。
     *
     * @param online 当前请求认证通过后的在线身份，必须含有有效会话
     * @return 独立的身份快照，不引用可变的权限扩展
     */
    public static Identity snapshot(OnlineUserInfo online) {
        var result = new Identity();
        var user = online.getUser();
        var session = online.getSession();
        result.setUserId(user.getUserId());
        result.setUsername(user.getUsername());
        result.setName(user.getUsernameCn());
        result.setTenantId(user.getTenantId());
        result.setToken(session.getShaToken());
        result.setExpiresAt(session.getExpireTimeSeconds());
        /*
         * 外部加载器的扩展映射可能包含任意业务对象，只复制拦截器需要的授权字段。
         */
        var grants = new ArrayList<SecurityAuthority>();
        for (var item : online.getAuthorityList()) {
            if (!item.isEnabled()) continue;
            var grant = new SecurityAuthority();
            grant.setEnabled(true);
            grant.setRoleCode(item.getRoleCode());
            grant.setRoleName(item.getRoleName());
            grant.setAuthorityCode(item.getAuthorityCode());
            grant.setAuthorityName(item.getAuthorityName());
            grant.setAuthorityType(item.getAuthorityType());
            grant.setMenuCode(item.getMenuCode());
            grant.setParentMenuCode(item.getParentMenuCode());
            grant.setMenuName(item.getMenuName());
            grant.setOrder(item.getOrder());
            grant.setPath(item.getPath());
            grant.setGroup(item.getGroup());
            grants.add(grant);
        }
        result.setAuthorities(grants);
        return result;
    }

    /**
     * 在本地存储中撤销指定令牌，不允许按用户名跨租户批量注销。
     *
     * @param token 访问令牌
     * @return 成功撤销有效会话时为真
     */
    @Override
    public boolean revoke(String token) {
        if (StrUtil.isBlank(token)) return false;
        return ThreadEasy4jContext.isolated(() -> {
            var session = sessions.getSession(token);
            if (session == null || !session.isValid() || !token.equals(session.getShaToken())) return false;
            sessions.deleteSession(token);
            return true;
        });
    }

    /**
     * 续期时采用服务端窗口，时长不得超过本地配置。
     *
     * @param token 访问令牌
     * @param seconds 期望有效秒数
     * @return 到期时间毫秒值，无有效会话或参数不合法时为空
     */
    @Override
    public Long refresh(String token, int seconds) {
        if (StrUtil.isBlank(token) || seconds <= 0) return null;
        return ThreadEasy4jContext.isolated(() -> {
            int limit = Easy4j.getEjSysProperties().getSauth().getSessionExpireTimeSeconds();
            var session = sessions.refreshSession(token, Math.min(limit, seconds), TimeUnit.SECONDS);
            return session == null ? null : session.getExpireTimeSeconds();
        });
    }
}
