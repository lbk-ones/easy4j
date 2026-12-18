package io.github.lbkones.sauth.oauth;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.rbac.RbacTables.Application;
import io.github.lbkones.pure.crypto.CryptoException;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.crypto.SecureUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * OAuth2 授权码及不透明访问令牌的持久化边界。集群使用同一主库，以条件删除决定唯一兑换者。
 * 对象可并发复用，事务仅覆盖数据库写入，过期清理不创建常驻线程。
 */
@Slf4j
final class OAuthGrants {
    private static final String CODE = "code";
    private static final String ACCESS = "access_token";
    private static final Pattern OPAQUE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Pattern VERIFIER = Pattern.compile("[A-Za-z0-9._~-]{43,128}");
    private final IDBAccess orm;
    private final TransactionTemplate transactions;
    private final int codeSeconds;
    private final int tokenSeconds;
    private final AtomicLong nextCleanup = new AtomicLong();

    /**
     * 校验有效期并保留当前应用启动时的设置。
     *
     * @param orm 当前主库的事务型访问器，关闭 SQL 参数打印
     * @param transactions 与访问器绑定相同数据源的事务模板
     * @param settings 授权服务器配置
     * @throws IllegalArgumentException 有效期越界
     */
    OAuthGrants(IDBAccess orm, TransactionTemplate transactions, SauthProperties.OAuth2 settings) {
        this.orm = orm;
        this.transactions = transactions;
        codeSeconds = settings.getCodeTtlSeconds();
        tokenSeconds = settings.getAccessTokenTtlSeconds();
        if (codeSeconds < 1 || codeSeconds > 600 || tokenSeconds < 1 || tokenSeconds > 86400) {
            throw new IllegalArgumentException("OAuth2 授权码有效期需为 1 至 600 秒，访问令牌需为 1 至 86400 秒");
        }
    }

    /**
     * 为已通过应用可见性检查的会话签发一次性授权码。
     *
     * @param app 已校验的保密客户端
     * @param session 当前有效登录会话
     * @param scope 已核对的授权范围
     * @param challenge 客户端给出的 S256 挑战值
     * @return 仅交给登记回调地址的随机授权码
     * @throws OAuthFailure 会话已过期
     */
    String issue(Application app, SecuritySession session, String scope, String challenge) {
        cleanup();
        var grant = new OAuthGrant();
        grant.setClientId(app.getClientId());
        grant.setTenantId(app.getTenantId());
        grant.setUserId(session.getUserId());
        grant.setClientBinding(OAuthClients.binding(app));
        grant.setGrantedScope(scope);
        grant.setChallenge(challenge);
        String code = seal(grant, session, CODE, codeSeconds);
        transactions.executeWithoutResult(tx -> CheckUtils.checkTrue(
                orm.save(grant, OAuthGrant.class) == null, "授权码保存失败"));
        return code;
    }

    /**
     * 解析已认证客户端的授权码并校验 PKCE 证明。错误证明不得撤销他人的有效令牌。
     *
     * @param app 已认证的客户端
     * @param code 授权码
     * @param verifier 原始 PKCE 校验字符串
     * @return 等待原子兑换的授权记录
     * @throws OAuthFailure 授权码不可用、已消费或证明不匹配
     */
    OAuthGrant code(Application app, String code, String verifier) {
        if (code == null || !OPAQUE.matcher(code).matches() || verifier == null || !VERIFIER.matcher(verifier).matches()) {
            throw new OAuthFailure(400, "invalid_grant");
        }
        String hash = DigestUtil.sha256Hex(code);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(DigestUtil.sha256().digest(verifier));
        var grant = orm.queryByPrimaryKey(hash, OAuthGrant.class);
        if (grant == null) {
            /*
             * RFC 6749 第 4.1.2 节建议撤销重放授权码已签发的令牌。
             * 同时限定客户端和证明，避免仅凭截获的授权码干扰其他客户端。
             */
            revokeReplay(app, hash, challenge);
            throw new OAuthFailure(400, "invalid_grant");
        }
        if (!CODE.equals(grant.getGrantKind()) || !valid(app, grant)
                || !MessageDigest.isEqual(grant.getChallenge().getBytes(StandardCharsets.US_ASCII),
                challenge.getBytes(StandardCharsets.US_ASCII))) {
            throw new OAuthFailure(400, "invalid_grant");
        }
        return grant;
    }

    /**
     * 将一次性授权码兑换为访问令牌。并发竞争失败时不返回令牌，落库失败则保留原码供重试。
     *
     * @param app 本次认证的客户端
     * @param grant 已核对证明和实时访问权限的授权码记录，仅供当前请求使用
     * @param session 当前登录会话
     * @return 标准令牌响应，过期时间为剩余秒数
     * @throws OAuthFailure 授权码过期、被并发消费或会话已过期
     */
    Map<String, Object> exchange(Application app, OAuthGrant grant, SecuritySession session) {
        String source = grant.getGrantHash();
        String token = transactions.execute(tx -> {
            int removed = orm.delete(WhereBuild.get().eq("grant_hash", source).eq("grant_kind", CODE)
                    .eq("client_id", app.getClientId()).gt("expires_at", SystemClock.now() / 1000L), OAuthGrant.class);
            if (removed != 1) return null;
            grant.setSourceHash(source);
            String issued = seal(grant, session, ACCESS, tokenSeconds);
            CheckUtils.checkTrue(orm.save(grant, OAuthGrant.class) == null, "访问令牌保存失败");
            return issued;
        });
        if (token == null) {
            revokeReplay(app, source, grant.getChallenge());
            throw new OAuthFailure(400, "invalid_grant");
        }
        return Map.of("access_token", token, "token_type", "Bearer", "scope", grant.getGrantedScope(),
                "expires_in", grant.getExpiresAt() - grant.getIssuedAt());
    }

    /**
     * 只读取格式正确的访问令牌，授权码不能当作访问令牌使用。
     *
     * @param token 原始凭据，可为空
     * @return 未过期的访问令牌记录，未命中时为空
     */
    OAuthGrant access(String token) {
        if (token == null || !OPAQUE.matcher(token).matches()) return null;
        var grant = orm.queryByPrimaryKey(DigestUtil.sha256Hex(token), OAuthGrant.class);
        return grant != null && ACCESS.equals(grant.getGrantKind())
                && grant.getExpiresAt() > SystemClock.now() / 1000L ? grant : null;
    }

    /**
     * 将凭据绑定到原应用、原始配置与租户，阻止跨客户端内省和轮换后的使用。
     *
     * @param app 当前启用的客户端
     * @param grant 已加载的凭据
     * @return 凭据是否有效且尚未过期
     */
    boolean valid(Application app, OAuthGrant grant) {
        return app.getClientId().equals(grant.getClientId()) && app.getTenantId().equals(grant.getTenantId())
                && OAuthClients.binding(app).equals(grant.getClientBinding())
                && grant.getExpiresAt() > SystemClock.now() / 1000L;
    }

    /**
     * 用持有者提交的高熵随机值还原会话引用，数据库摘要不能用来直接登录。
     *
     * @param grant 与原始凭据摘要相符的记录
     * @param raw 授权码或访问令牌
     * @return 供会话策略查询的内部令牌，认证解密失败时为空
     */
    String sessionKey(OAuthGrant grant, String raw) {
        try {
            return SecureUtil.aes(Base64.getUrlDecoder().decode(raw)).decryptStr(grant.getSessionCipher());
        } catch (CryptoException | IllegalArgumentException invalid) {
            return null;
        }
    }

    /**
     * 幂等地撤销本客户端访问令牌，不泄露凭据是否存在。
     *
     * @param app 已认证的客户端
     * @param token 待撤销凭据
     */
    void revoke(Application app, String token) {
        if (token == null || !OPAQUE.matcher(token).matches()) return;
        transactions.executeWithoutResult(tx -> orm.delete(WhereBuild.get().eq("client_id", app.getClientId())
                .eq("grant_kind", ACCESS).eq("grant_hash", DigestUtil.sha256Hex(token)), OAuthGrant.class));
    }

    /**
     * 在兑换事务之外处理已确认的重放，使撤销不随协议错误回滚。
     *
     * @param app 已认证的客户端
     * @param source 授权码摘要
     * @param challenge 按本次证明计算的挑战值
     */
    private void revokeReplay(Application app, String source, String challenge) {
        transactions.executeWithoutResult(tx -> orm.delete(WhereBuild.get().eq("client_id", app.getClientId())
                .eq("source_hash", source).eq("challenge", challenge), OAuthGrant.class));
    }

    /**
     * 为一次签发生成独立随机值。凭据本身是随机的 AES 密钥，只在此处和持有者手中出现。
     * 密文包含独立的随机数和认证标签，数据库只需要摘要即可索引授权记录。
     *
     * @param grant 当前请求独有的待写记录
     * @param session 已校验的会话，过期时间为毫秒
     * @param kind 授权码或访问令牌
     * @param ttl 最长存活秒数
     * @return 未持久化的随机明文
     * @throws OAuthFailure 剩余会话不足一秒
     */
    private String seal(OAuthGrant grant, SecuritySession session, String kind, int ttl) {
        long now = SystemClock.now() / 1000L;
        long expiry = Math.min(now + ttl, session.getExpireTimeSeconds() / 1000L);
        if (expiry <= now) throw new OAuthFailure(400, "invalid_grant");
        String raw = OAuthClients.randomValue();
        grant.setGrantKind(kind);
        grant.setGrantHash(DigestUtil.sha256Hex(raw));
        grant.setSessionCipher(SecureUtil.aes(Base64.getUrlDecoder().decode(raw)).encryptBase64(session.getShaToken()));
        grant.setIssuedAt(now);
        grant.setExpiresAt(expiry);
        return raw;
    }

    /**
     * 每个实例每分钟至多发起一次过期回收。回收失败只记录告警，不降低实时过期校验要求。
     */
    private void cleanup() {
        long now = SystemClock.now() / 1000L;
        long next = nextCleanup.get();
        if (next > now || !nextCleanup.compareAndSet(next, now + 60)) return;
        try {
            transactions.executeWithoutResult(tx -> orm.delete(WhereBuild.get().lt("expires_at", now), OAuthGrant.class));
        } catch (RuntimeException failed) {
            log.warn("清理过期 OAuth2 凭据失败，将在下次签发时重试", failed);
        }
    }
}
