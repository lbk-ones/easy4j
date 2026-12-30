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
package io.github.lbkones.sauth.domain;

import io.github.lbkones.sauth.login.LoginAccount;

import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.crypto.DigestUtil;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.sauth.authentication.JWTUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import lombok.Data;

import java.util.Date;

/**
 * 登录会话，由配置的会话策略持久化。普通业务令牌与单点登录浏览器凭据分开验证。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Data
@JdbcTable(name = "sys_sec_session")
@DDLTable(tableName = "sys_sec_session", comment = "登录会话", indexes = {
        @DDLIndex(name = "ux_sec_token", keys = "sha_token", type = IndexType.UNIQUE),
        @DDLIndex(name = "ix_sec_session_user", keys = {"username", "tenant_id"}),
        @DDLIndex(name = "ix_sec_session_list", keys = {"tenant_id", "is_invalid", "session_id"}),
        @DDLIndex(name = "ix_sec_expiry", keys = "expire_time_seconds")
})
public class SecuritySession implements ISecurityEasy4jSession {
    /**
     * 仅授权服务的登录入口能创建此类会话，旧业务令牌不具备单点登录资格。
     */
    public static final int PORTAL_TOKEN = 1;


    /**
     * sessionId
     */
    @Schema(description = "主键ID")
    @DDLField(name = "session_id", isPrimary = true, isAutoIncrement = true)
    private Long sessionId;


    /**
     * 用户名（账号）
     */
    @Schema(description = "用户名（账号）")
    private String username;

    /**
     * 租户ID
     */
    @Schema(description = "租户ID")
    @DDLField(name = "tenant_id")
    private Long tenantId;


    /**
     * 访问token
     */
    @Schema(description = "访问token")
    @DDLField(name = "sha_token", dataLength = 128, isNotNull = true, comment = "访问令牌摘要")
    private String shaToken;


    /**
     * 原始TOKEN(通过原始token生成访问token)
     */
    @Schema(description = "原始TOKEN(通过原始token生成访问token)")
    @DDLField(name = "real_token", dataLength = 1024, isNotNull = true, comment = "签名令牌原文")
    private String realToken;


    /**
     * 过期时间
     */
    @Schema(description = "过期时间")
    @DDLField(name = "expire_time_seconds")
    private Long expireTimeSeconds;


    /**
     * 用户姓名（中文）
     */
    @Schema(description = "用户姓名（中文）")
    @DDLField(name = "username_cn")
    private String usernameCn;


    /**
     * 访问token随机值
     */
    @Schema(description = "访问token随机值")
    @DDLField(name = "sha_token_salt")
    private String shaTokenSalt;


    /**
     * 用户姓名（英文）
     */
    @Schema(description = "用户姓名（英文）")
    @DDLField(name = "username_en")
    private String usernameEn;


    /**
     * UA
     */
    @Schema(description = "UA")
    @DDLField(name = "user_agent", dataLength = 1024)
    private String userAgent;


    /**
     * 是否失效 0在线 1被踢
     */
    @Schema(description = "是否失效 0在线 1被踢")
    @DDLField(name = "is_invalid", isNotNull = true, defInt = 0, comment = "会话撤销标记，0 未撤销，1 已撤销")
    private Integer isInvalid = 0;


    /**
     * 单点登录凭据为 PORTAL_TOKEN，其他值沿用业务会话语义。
     */
    @Schema(description = "会话凭据类型")
    @DDLField(name = "sha_token_type")
    private Integer shaTokenType;


    /**
     * 设备唯一ID
     */
    @Schema(description = "设备唯一ID")
    @DDLField(name = "device_id")
    private String deviceId;


    /**
     * 会话IP
     */
    @Schema(description = "会话IP")
    private String ip;


    /**
     * 用户ID
     */
    @Schema(description = "用户ID")
    @DDLField(name = "user_id")
    private Long userId;

    /**
     * 昵称
     */
    @Schema(description = "昵称")
    @DDLField(name = "nick_name")
    private String nickName;


    @Schema(description = "创建人用户代码")
    @DDLField(name = "create_by")
    private String createBy;

    @Schema(description = "创建人姓名")
    @DDLField(name = "create_name")
    private String createName;

    @Schema(description = "创建时间")
    @DDLField(name = "create_time")
    private Date createTime;

    @Schema(description = "更新人代码")
    @DDLField(name = "update_by")
    private String updateBy;

    @Schema(description = "更新人姓名")
    @DDLField(name = "update_name")
    private String updateName;

    @Schema(description = "更新时间")
    @DDLField(name = "last_update_time")
    private Date lastUpdateTime;


    /**
     * 核对服务端写入的会话用途，不从请求头或 Cookie 名称推断认证方式。
     *
     * @return 是否由统一登录页完成凭据校验
     */
    @JsonIgnore
    public boolean isPortalSession() {
        return Integer.valueOf(PORTAL_TOKEN).equals(shaTokenType);
    }

    /**
     * 核对存储的摘要，字段缺失时按无效会话处理。
     *
     * @return 摘要非空且匹配时返回真
     */
    public boolean isNotTampered() {
        return StrUtil.isNotBlank(shaToken) && shaToken.equals(genShaToken());
    }

    /**
     * 为已有签名令牌和盐生成访问摘要，保留旧会话的摘要格式。
     *
     * @return 缺少必要输入时返回空串
     */
    public String genShaToken() {
        if (StrUtil.hasBlank(this.realToken, this.shaTokenSalt)) return "";
        return DigestUtil.sha1Hex(realToken + this.shaTokenSalt);
    }

    /**
     * 根据以毫秒存储的绝对时间判断会话是否在有效期内。
     *
     * @return 到期瞬间及之后均为假
     */
    public boolean isNotExpired() {
        return expireTimeSeconds != null && SystemClock.now() < expireTimeSeconds;
    }

    /**
     * 生成仅供当前会话使用的随机盐。
     *
     * @return 随机字符串
     */
    public String genSalt() {
        return RandomUtil.randomString(5);
    }

    /**
     * 检查有效期、摘要及撤销状态。
     *
     * @return 所有字段均有效时允许访问
     */
    @JsonIgnore
    public boolean isValid() {
        return Integer.valueOf(0).equals(isInvalid) && isNotExpired() && isNotTampered();
    }

    /**
     * 为已认证用户创建会话，并固化此次请求的租户和设备信息。
     *
     * @param reqUser 完成账号和租户校验的请求
     * @return 初始化后的当前会话
     */
    public SecuritySession init(ISecurityEasy4jUser reqUser) {
        String username = reqUser.getUsername();
        String usernameCn = reqUser.getUsernameCn();
        /*
         * 会话时长和签名密钥取自同一次配置读取，签发令牌时无需再查询环境。
         */
        var settings = Easy4j.getSauthProperties();
        long duration = settings.getSessionExpireTimeSeconds() * 1000L;
        long expireTimeMilli = SystemClock.now() + duration;
        this.shaTokenType = reqUser instanceof LoginAccount input && input.isPortal() ? PORTAL_TOKEN : null;
        this.realToken = JWTUtils.genJwtToken(username, usernameCn, expireTimeMilli, settings.getJwtSecret());
        this.shaTokenSalt = genSalt();
        this.shaToken = genShaToken();
        this.isInvalid = 0;
        this.username = reqUser.getUsername();
        this.usernameCn = usernameCn;
        this.userId = reqUser.getUserId();
        this.createTime = new Date();
        this.expireTimeSeconds = expireTimeMilli;
        this.deviceId = reqUser.getDeviceId();
        this.ip = reqUser.getIp();
        this.userAgent = reqUser.getUserAgent();
        this.tenantId = reqUser.getTenantId();
        return this;
    }

}
