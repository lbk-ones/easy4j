package io.github.lbkones.sauth.oauth;

import io.github.lbkones.sauth.login.LoginDenied;
import io.github.lbkones.sauth.login.LoginGuard;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.controller.RbacController.AppView;
import io.github.lbkones.sauth.controller.RbacIdentity;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.rbac.RbacTables.Application;
import io.github.lbkones.sauth.session.SessionStrategy;
import io.github.lbkones.pure.text.StrUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 租户内第一方保密客户端的 OAuth2 授权服务，授权由管理员预先配置。
 * 复用本地账号、会话存储和 RBAC，服务端不缓存访问决策，实例由当前应用共享。
 */
public final class OAuthServer {
    private static final Pattern CHALLENGE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Pattern CLIENT = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private final IDBAccess orm;
    private final SecurityService security;
    private final SessionStrategy sessions;
    private final RbacService rbac;
    private final RbacIdentity directory;
    private final OAuthGrants grants;

    /**
     * 在授权主库上创建服务。会话存储与登录接口一致，既可使用数据库也可使用 Redis。
     *
     * @param source 授权主数据源
     * @param security 现有账号密码认证入口
     * @param sessions 当前应用会话策略
     * @param settings 授权码和令牌有效期配置
     * @throws IllegalArgumentException 有效期越界
     */
    public OAuthServer(DataSource source, SecurityService security, SessionStrategy sessions,
                       SauthProperties.OAuth2 settings) {
        this.security = security;
        this.sessions = sessions;
        orm = OrmFactory.getInternal(source, config -> config.setInTransaction(true).setPrintSqlIs(false));
        rbac = new RbacService(orm);
        directory = new RbacIdentity(orm, rbac);
        grants = new OAuthGrants(orm, new TransactionTemplate(new DataSourceTransactionManager(source)), settings);
    }

    /**
     * 单次请求解析出的有效主体。包含内部会话引用，不能直接序列化或写入日志。
     */
    @RequiredArgsConstructor
    static final class Principal {
        private final SecuritySession session;
        private final SecurityUser user;
        private final List<AppView> apps;

        /**
         * 检查指定租户是否与当前会话匹配。
         *
         * @param tenant 可选租户，未指定时接受当前租户
         * @return 当前会话是否适用于此次请求
         */
        boolean accepts(Long tenant) {
            return tenant == null || tenant.equals(session.getTenantId());
        }

        /**
         * 只返回工作台需要的公开信息，不包含会话和账号敏感字段。
         *
         * @return 已过滤的成员与应用列表
         */
        Map<String, Object> workbench() {
            return Map.of("tenantId", session.getTenantId(), "username", user.getUsername(),
                    "name", StrUtil.blankToDefault(user.getUsernameCn(), user.getUsername()), "applications", apps);
        }

        /**
         * 仅允许通过租户内应用编码或已解析的全局客户端标识进入已授权的登记入口。
         *
         * @param code 租户内应用编码，可为空
         * @param clientId 全局标识，与编码二选一
         * @return 安全的应用启动入口，不拼接任何令牌
         * @throws OAuthFailure 应用不可见或入口不安全
         */
        String entry(String code, String clientId) {
            var app = apps.stream().filter(item -> clientId == null
                            ? item.code().equals(code) : clientId.equals(item.clientId()))
                    .findFirst().orElseThrow(() -> new OAuthFailure(403, "access_denied"));
            if (StrUtil.isNotBlank(app.entryUrl())) {
                try {
                    URI entry = URI.create(app.entryUrl());
                    if (OAuthClients.secureAddress(entry)) return entry.toASCIIString();
                } catch (IllegalArgumentException invalid) {
                    throw new OAuthFailure(403, "access_denied");
                }
            }
            throw new OAuthFailure(403, "access_denied");
        }

        /**
         * 按租户和客户端双重核对，避免同名应用混用权限。
         *
         * @param app 本次请求的启用应用
         * @return 当前会话可访问的应用，不可见时为空
         */
        AppView application(Application app) {
            if (!accepts(app.getTenantId())) return null;
            return apps.stream().filter(item -> app.getClientId().equals(item.clientId())
                    && app.getAppCode().equals(item.code())).findFirst().orElse(null);
        }
    }

    /**
     * 仅使用内置账号密码认证。由单点登录端点统一设置专属 Cookie，不另发业务令牌 Cookie。
     *
     * @param account 只含本次请求账号、密码、租户和设备信息的对象
     * @return 仅供设置 HttpOnly Cookie 的内部会话标识
     * @throws OAuthFailure 登录凭据错误或成员不在该租户内
     */
    String login(SecurityUser account) {
        account.setOpenApiAuthenticationIs(true);
        try {
            var online = security.authentication(account, null);
            return online.getSession().getShaToken();
        } catch (LoginDenied rejected) {
            throw new OAuthFailure(rejected.getStatus(), rejected.getCode());
        } catch (EasyException rejected) {
            throw new OAuthFailure(401, "invalid_credentials");
        } finally {
            account.setPassword(null);
        }
    }

    /**
     * 只撤销当前浏览器持有的会话，所有引用它的授权码和访问令牌即刻失效。
     *
     * @param key 浏览器会话标识，空时不做操作
     */
    void logout(String key) {
        if (StrUtil.isBlank(key) || key.length() > 128) return;
        SecuritySession session = sessions.getSession(key);
        if (session != null && session.isPortalSession() && key.equals(session.getShaToken())) {
            sessions.deleteSession(key);
        }
    }

    /**
     * 按原会话定位租户，重新验证账号、成员、组织、角色和应用关联。
     * 禁止通过用户名查找最近一次登录，避免用户同时登录多个租户时串用身份。
     *
     * @param key 当前会话标识，可为空
     * @return 通过全部校验的主体，无效或已撤销时为空
     */
    Principal current(String key) {
        if (StrUtil.isBlank(key) || key.length() > 128) return null;
        SecuritySession session = sessions.getSession(key);
        if (session == null || !session.isPortalSession() || !key.equals(session.getShaToken()) || !session.isValid()
                || session.getTenantId() == null || session.getUserId() == null) return null;
        SecurityUser user = orm.queryByPrimaryKey(session.getUserId(), SecurityUser.class);
        if (!RbacIdentity.enabled(user) || !LoginGuard.sessionCurrent(user, session)
                || !Objects.equals(user.getUsername(), session.getUsername())) return null;
        user.setTenantId(session.getTenantId());
        var online = new OnlineUserInfo(session, user);
        try {
            online.setAuthorityList(rbac.authorities(user.getUserId(), user.getTenantId()));
            return new Principal(session, user, directory.applications(online));
        } catch (EasyException inactive) {
            return null;
        }
    }

    /**
     * 按全局标识精确查找启用应用，显式校验 Java 字符串防止宽松排序规则放行变体。
     *
     * @param clientId 全局应用标识
     * @return 当前应用，未启用或不存在时为空
     */
    private Application client(String clientId) {
        if (clientId == null || !CLIENT.matcher(clientId).matches()) return null;
        var app = orm.queryOne(WhereBuild.get().eq("client_id", clientId).eq("active", 1), Application.class);
        return app != null && clientId.equals(app.getClientId()) ? app : null;
    }

    /**
     * 为应用直达或授权请求解析租户。只有精确匹配已登记回调后才允许对外重定向。
     *
     * @param clientId 客户端标识
     * @param redirect 授权请求的原始回调地址，工作台直达时传空
     * @return 可继续处理的启用应用
     * @throws OAuthFailure 标识不存在、回调不一致或应用尚未配置密钥
     */
    Application target(String clientId, String redirect) {
        var app = client(clientId);
        if (app == null || redirect != null && (!redirect.equals(app.getRedirectUri())
                || !OAuthClients.validRedirect(redirect) || StrUtil.isBlank(app.getClientSecretHash()))) {
            throw new OAuthFailure(400, "invalid_request");
        }
        return app;
    }

    /**
     * 认证令牌、内省和撤销接口的保密客户端，禁止在请求体或查询参数中指定替代凭据。
     *
     * @param id Basic 认证中的客户端标识
     * @param secret 本次提交的明文客户端密钥
     * @return 已认证的应用
     * @throws OAuthFailure 认证失败或尚未开通授权码
     */
    Application authenticate(String id, String secret) {
        var app = client(id);
        if (app == null || !OAuthClients.matches(app, secret) || !OAuthClients.validRedirect(app.getRedirectUri())) {
            throw new OAuthFailure(401, "invalid_client");
        }
        return app;
    }

    /**
     * 校验授权范围和 S256 挑战值，不支持隐式授权、密码模式或降级到明文 PKCE。
     *
     * @param app 已核对回调的应用
     * @param params 单值授权请求参数
     * @return 规范化且未超出登记范围的授权范围
     * @throws OAuthFailure 协议类型、范围或挑战值无效
     */
    String validate(Application app, Map<String, String> params) {
        if (!"code".equals(params.get("response_type"))) throw new OAuthFailure(400, "unsupported_response_type");
        if (!"S256".equals(params.get("code_challenge_method"))
                || !CHALLENGE.matcher(params.getOrDefault("code_challenge", "")).matches()) {
            throw new OAuthFailure(400, "invalid_request");
        }
        try {
            String scope = OAuthClients.scopes(params.getOrDefault("scope", OAuthClients.PROFILE));
            String allowed = StrUtil.blankToDefault(app.getAllowedScopes(), OAuthClients.PROFILE);
            if (!Arrays.asList(allowed.split(" ")).containsAll(Arrays.asList(scope.split(" ")))) {
                throw new OAuthFailure(400, "invalid_scope");
            }
            return scope;
        } catch (EasyException invalid) {
            throw new OAuthFailure(400, "invalid_scope");
        }
    }

    /**
     * 为已预授权的应用生成单次授权码，不把登录会话暴露给应用。
     *
     * @param app 已验证的应用
     * @param principal 当前有效会话
     * @param scope 已验证的申请范围
     * @param challenge 已校验格式的 S256 挑战值
     * @return 一次性授权码
     * @throws OAuthFailure 该成员没有应用访问权或登录已过期
     */
    String authorize(Application app, Principal principal, String scope, String challenge) {
        if (principal.application(app) == null) throw new OAuthFailure(403, "access_denied");
        return grants.issue(app, principal.session, scope, challenge);
    }

    /**
     * 根据授权码和 PKCE 证明兑换令牌，兑换时再次校验登录会话和应用访问资格。
     *
     * @param app 已通过客户端认证的应用
     * @param form 令牌端点单值表单
     * @return 包含访问令牌、有效期和范围的响应
     * @throws OAuthFailure 授权类型、客户端、回调地址、授权码或 PKCE 校验失败
     */
    Map<String, Object> token(Application app, Map<String, String> form) {
        if (!"authorization_code".equals(form.get("grant_type"))) throw new OAuthFailure(400, "unsupported_grant_type");
        if (!app.getRedirectUri().equals(form.get("redirect_uri"))) throw new OAuthFailure(400, "invalid_grant");
        String code = form.get("code");
        var grant = grants.code(app, code, form.get("code_verifier"));
        var principal = holder(app, grant, code);
        if (principal == null) throw new OAuthFailure(400, "invalid_grant");
        return grants.exchange(app, grant, principal.session);
    }

    /**
     * 授权码、令牌内省和用户信息共用同一套实时身份及访问权核对。
     *
     * @param app 授权应用
     * @param grant 未过期且已校验客户端绑定的凭据
     * @param raw 原始授权码或访问令牌
     * @return 仍具备访问资格的持有者，已失效时为空
     */
    private Principal holder(Application app, OAuthGrant grant, String raw) {
        Principal principal = current(grants.sessionKey(grant, raw));
        if (principal == null || !grant.getUserId().equals(principal.user.getUserId())
                || principal.application(app) == null) return null;
        return principal;
    }

    /**
     * 按 RFC 7662 内省访问令牌。跨应用、失效、已撤销或未知令牌只返回 active 为 false。
     *
     * @param caller 已经认证的应用，仅资源所有者信息接口可传空
     * @param token 待查询的不透明访问令牌
     * @return 令牌有效性、稳定主体、受众、授权范围和秒级时间戳
     */
    Map<String, Object> introspect(Application caller, String token) {
        var grant = grants.access(token);
        if (grant == null) return Map.of("active", false);
        var app = caller == null ? client(grant.getClientId()) : caller;
        if (app == null || !grants.valid(app, grant)) return Map.of("active", false);
        var principal = holder(app, grant, token);
        if (principal == null) return Map.of("active", false);
        var claims = new LinkedHashMap<String, Object>();
        claims.put("active", true);
        claims.put("client_id", grant.getClientId());
        claims.put("aud", grant.getClientId());
        claims.put("token_type", "Bearer");
        claims.put("scope", grant.getGrantedScope());
        claims.put("sub", grant.getTenantId() + ":" + grant.getUserId());
        claims.put("tenant_id", grant.getTenantId());
        claims.put("iat", grant.getIssuedAt());
        claims.put("exp", grant.getExpiresAt());
        var scopes = Arrays.asList(grant.getGrantedScope().split(" "));
        if (scopes.contains(OAuthClients.PROFILE)) {
            claims.put("username", principal.user.getUsername());
            claims.put("name", principal.user.getUsernameCn());
            claims.put("user_id", grant.getUserId());
        }
        if (scopes.contains("permissions")) {
            claims.put("permissions", principal.application(app).permissions());
        }
        return claims;
    }

    /**
     * 按客户端撤销其签发的访问令牌，不影响工作台或其他应用会话。
     *
     * @param app 已通过认证的客户端
     * @param token 待撤销访问令牌
     */
    void revoke(Application app, String token) {
        grants.revoke(app, token);
    }
}
