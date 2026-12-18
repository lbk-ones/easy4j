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
package io.github.lbkones.base.properties;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 统一绑定 easy4j.sauth 下的认证、登录策略和授权选项。单点登录按字段继承普通登录策略。
 * 这些配置由应用启动时绑定，密钥不参与字符串输出。
 */
@Getter
@Setter
public class SauthProperties {
    /**
     * 是否启用认证和授权，默认关闭。
     */
    @SpringVs(desc = "是否启用认证和授权，默认关闭。")
    private boolean enabled;

    /**
     * 是否作为认证服务端管理用户与会话，默认关闭。
     */
    @SpringVs(desc = "是否作为认证服务端管理用户与会话，默认关闭。")
    private boolean server;

    /**
     * 客户端调用通道。已有应用继续通过 Nacos 发现并使用 HTTP。
     */
    public enum ClientTransport {
        NACOS, EJ_RPC
    }

    /**
     * 仅在启用认证且非服务端时选择远程调用实现。
     */
    private ClientTransport clientTransport = ClientTransport.NACOS;

    /**
     * ej-rpc 服务端导出的逻辑服务名，支持引用配置覆盖目标地址。
     */
    private String rpcServiceName = "easy4j-ns-server";

    /**
     * 会话存储，默认 db，启用 Redis 时可选 redis。
     */
    @SpringVs(desc = "会话存储，默认 db，启用 Redis 时可选 redis。")
    private String sessionStorageType = "db";

    /**
     * JWT 签名和验签密钥，部署时应通过环境变量覆盖。
     */
    @SpringVs(desc = "JWT 签名和验签密钥，部署时应通过环境变量覆盖。")
    private String jwtSecret = "31a9gquinkaywjlxuhtlailg7sa56h5a856adf7i38";

    /**
     * 会话有效期，单位为秒，默认 10800 秒。
     */
    @SpringVs(desc = "会话有效期，单位为秒，默认 10800 秒。")
    private int sessionExpireTimeSeconds = 60 * 60 * 3;

    /**
     * 剩余有效期小于或等于此值时续期，单位为秒，默认 600 秒。
     */
    @SpringVs(desc = "剩余有效期小于或等于此值时续期，单位为秒，默认 600 秒。")
    private int sessionRefreshTimeRemaining = 60 * 10;

    /**
     * 非租户模式的固定登录账号。
     */
    @SpringVs(desc = "非租户模式的固定登录账号。")
    private String username;

    /**
     * 固定账号的中文显示名。
     */
    @SpringVs(desc = "固定账号的中文显示名。")
    private String usernameCn;

    /**
     * 固定账号密码，美元符号开头的值按环境变量名解析。
     */
    @SpringVs(desc = "固定账号密码，美元符号开头的值按环境变量名解析。")
    private String password;

    /**
     * 用户来源，default 使用内置表，extra 使用外部加载器。
     */
    @SpringVs(desc = "用户来源，default 使用内置表，extra 使用外部加载器。")
    private String userImplType = "default";

    /**
     * 是否缓存外部权限。内置授权按租户实时查询。
     */
    @SpringVs(desc = "是否缓存外部权限。内置授权按租户实时查询。")
    private boolean cacheAuthority;

    /**
     * 是否向 Nacos 注册认证服务，单体部署时关闭。
     */
    @SpringVs(desc = "是否向 Nacos 注册认证服务，单体部署时关闭。")
    private boolean registerToNacos = true;

    /**
     * 认证扫描包前缀，多个用逗号分隔，默认为启动类所在包。
     */
    @SpringVs(desc = "认证扫描包前缀，多个用逗号分隔，默认为启动类所在包。")
    private String scanPackagePrefix;

    /**
     * 非租户模式重复登录策略，可选 default、new、reject、public 或 kick。
     */
    @SpringVs(desc = "非租户模式重复登录策略，可选 default、new、reject、public 或 kick。")
    private String sessionRepeatStrategy = "default";

    /**
     * 开放接口的访问口令列表，未配置时为空。
     */
    @SpringVs(desc = "开放接口的访问口令列表，未配置时为空。")
    private List<AccessToken> accessTokens = List.of();

    /**
     * 是否通过 Cookie 携带令牌，默认读取请求头。
     */
    @SpringVs(desc = "是否通过 Cookie 携带令牌，默认读取请求头。")
    private boolean tokenUseCookie;

    /**
     * 是否限制脚本读取令牌 Cookie。
     */
    @SpringVs(desc = "是否限制脚本读取令牌 Cookie。")
    private boolean tokenUseCookieHttponly;

    /**
     * 是否仅允许通过 HTTPS 传输令牌 Cookie。
     */
    @SpringVs(desc = "是否仅允许通过 HTTPS 传输令牌 Cookie。")
    private boolean tokenUseCookieSecure;

    /**
     * 令牌 Cookie 的域名，默认不指定。
     */
    @SpringVs(desc = "令牌 Cookie 的域名，默认不指定。")
    private String tokenUseCookieDomain;

    /**
     * 令牌 Cookie 的有效路径，默认为根路径。
     */
    @SpringVs(desc = "令牌 Cookie 的有效路径，默认为根路径。")
    private String tokenUseCookiePath = "/";

    /**
     * 令牌 Cookie 的跨站策略，默认为 Lax。
     */
    @SpringVs(desc = "令牌 Cookie 的跨站策略，默认为 Lax。")
    private String tokenUseCookieSameSite = "Lax";

    /**
     * 启用内置租户、成员、角色和资源授权。
     */
    private boolean rbacEnabled;

    /**
     * OAuth2 授权服务器与资源服务器分别启用，默认关闭。
     */
    private OAuth2 oauth2 = new OAuth2();

    /**
     * 内置账号登录策略，单点登录未指定的项按字段继承。
     */
    private Login login = new Login();

    /**
     * 登录策略只在配置绑定阶段修改，未设置的字段保留为空，供两个入口合并。
     */
    @Getter
    @Setter
    public static class Login {
        /**
         * 密码可用的标识列表，默认 username，可选 email、phone、idCard。
         */
        private List<String> identifiers;

        /**
         * 是否开启邮箱一次性验证码登录，默认关闭。
         */
        private Boolean emailCode;

        /**
         * 邮箱验证码有效期，默认 300 秒。
         */
        private Integer emailCodeSeconds;

        /**
         * 同邮箱最短重发间隔，默认 60 秒。
         */
        private Integer resendSeconds;

        /**
         * Spring 邮件发件地址，缺省使用 spring.mail.username。
         */
        private String mailFrom;

        /**
         * 新密码模板，默认 standard，可选 basic、strong、strict 或 custom。
         */
        private String passwordTemplate;

        /**
         * 自定义新密码正则，匹配完整密码。
         */
        private String passwordRegex;

        /**
         * 连续密码错误锁定阈值，默认 0 不自动锁定。
         */
        private Integer maxFailures;

        /**
         * 是否统计密码错误，默认关闭，配置正阈值时自动统计。
         */
        private Boolean countFailures;

        /**
         * 锁定持续时间，默认 900 秒。
         */
        private Integer lockSeconds;

        /**
         * 密码最长使用天数，默认 0 不限制。
         */
        private Integer passwordMaxDays;

        /**
         * 是否校验图形验证码，默认关闭。
         */
        private Boolean captcha;

        /**
         * 是否校验滑块位置，默认关闭。
         */
        private Boolean slider;

        /**
         * 图形和滑块挑战有效期，默认 120 秒。
         */
        private Integer challengeSeconds;
    }

    /**
     * 本地授权服务器仅用于内置租户目录，生命周期受登录会话限制。
     * 外部令牌内省使用独立的保密客户端，受众限定为当前应用。
     */
    @Getter
    @Setter
    public static class OAuth2 {
        /**
         * 登录页专属策略，未填字段沿用普通登录。
         */
        private Login login = new Login();

        /**
         * 统一登录标题。
         */
        private String portalTitle;

        /**
         * 登录页提示文案。
         */
        private String portalHint;

        /**
         * 应用内标识图片地址。
         */
        private String portalLogo;

        /**
         * 应用提供的登录模板类路径。
         */
        private String portalTemplate;

        /**
         * 应用提供的追加样式类路径。
         */
        private String portalCss;

        /**
         * 启用授权码、令牌内省、登录页和工作台，默认关闭。
         */
        @SpringVs(desc = "启用内置 OAuth2 授权服务器，需要本地账号、认证服务端和租户授权。")
        private boolean serverEnabled;

        /**
         * 单次授权码有效秒数，范围为 1 至 600。
         */
        @SpringVs(desc = "OAuth2 一次性授权码有效秒数，默认 90。")
        private int codeTtlSeconds = 90;

        /**
         * 访问令牌有效秒数，范围为 1 至 86400，最长不超过登录会话。
         */
        @SpringVs(desc = "OAuth2 访问令牌有效秒数，默认 3600，最长不超过登录会话。")
        private int accessTokenTtlSeconds = 3600;

        /**
         * 授权服务器的 HTTPS 令牌内省接口。
         */
        private String introspectionUri;
        /**
         * 内省客户端标识。
         */
        private String clientId;
        /**
         * 内省客户端密钥。
         */
        private String clientSecret;
        /**
         * 访问令牌必须包含的资源受众。
         */
        private String audience;
        /**
         * 可选的令牌作用域，配置后必须匹配。
         */
        private String requiredScope;
    }
}
