package io.github.lbkones.sauth.oauth;

import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import lombok.Getter;
import lombok.Setter;

/**
 * 共享数据库中的短期授权凭据。授权码和访问令牌只存摘要，原会话凭据用本次随机值封装。
 * 兑换原子地删除授权码并保存访问令牌，过期行在后续签发时回收。
 */
@Getter
@Setter
@DDLTable(tableName = "sys_sec_oauth_grant", comment = "单点登录临时授权", indexes = {
        @DDLIndex(name = "ix_sec_oauth_exp", keys = "expires_at"),
        @DDLIndex(name = "ix_sec_oauth_code", keys = "source_hash")
})
public class OAuthGrant {
    @DDLField(name = "grant_hash", dataLength = 64, isPrimary = true, comment = "凭据摘要")
    private String grantHash;
    @DDLField(name = "grant_kind", dataLength = 16, isNotNull = true, comment = "授权码或访问令牌")
    private String grantKind;
    @DDLField(name = "source_hash", dataLength = 64, comment = "签发访问令牌所用的授权码摘要")
    private String sourceHash;
    @DDLField(name = "tenant_id", isNotNull = true, comment = "授权租户")
    private Long tenantId;
    @DDLField(name = "user_id", isNotNull = true, comment = "授权用户")
    private Long userId;
    @DDLField(name = "client_id", dataLength = 64, isNotNull = true, comment = "客户端标识")
    private String clientId;
    @DDLField(name = "client_binding", dataLength = 64, isNotNull = true, comment = "签发时的客户端配置摘要")
    private String clientBinding;
    @DDLField(name = "session_cipher", dataLength = 512, isNotNull = true, comment = "认证加密的会话引用")
    private String sessionCipher;
    @DDLField(name = "granted_scope", dataLength = 512, isNotNull = true, comment = "授权范围")
    private String grantedScope;
    @DDLField(name = "challenge", dataLength = 43, isNotNull = true, comment = "S256 校验值")
    private String challenge;
    @DDLField(name = "issued_at", isNotNull = true, comment = "签发时间，秒")
    private Long issuedAt;
    @DDLField(name = "expires_at", isNotNull = true, comment = "失效时间，秒")
    private Long expiresAt;
}
