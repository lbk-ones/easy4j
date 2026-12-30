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

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.StrUtil;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertyState;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 统一绑定 easy4j.sauth 下的认证、登录策略和授权选项。单点登录按字段继承普通登录策略。
 * 固定账号的默认值在读取时根据列表推导，保留显式值且与属性绑定顺序无关。密钥不参与字符串输出。
 * 绑定时关联所属应用，缺省签名密钥随该环境回收，手动创建的实例独立持有密钥。
 */
@Getter
@Setter
public class SauthProperties implements EnvironmentAware {
    private static final String DEFAULT_JWT_SECRET = "31a9gquinkaywjlxuhtlailg7sa56h5a856adf7i38";
    private static final ConfigurationPropertyName ACCOUNTS_KEY =
            ConfigurationPropertyName.of("easy4j.sauth.accounts");
    private static final ConfigurationPropertyName FIRST_ACCOUNT = ACCOUNTS_KEY.append("[0]");
    private static final ConfigurationPropertyName FIRST_USERNAME = FIRST_ACCOUNT.append("username");
    private static final Pattern API_PATH_SEGMENT = Pattern.compile("[a-zA-Z0-9._~-]+");

    /**
     * 空值表示尚未指定认证开关，区别于显式关闭。
     */
    @Getter(AccessLevel.NONE)
    @SpringVs(desc = "是否启用认证和授权，配置 accounts 后默认开启，其他情况默认关闭。")
    private Boolean enabled;

    /**
     * 账号列表可让应用默认开启认证，显式开关优先。
     *
     * @return 当前是否启用认证和授权
     */
    public boolean isEnabled() {
        return enabled != null ? enabled : hasFixedAccounts();
    }

    /**
     * 保留原有布尔配置入口，显式值不随账号列表变化。
     *
     * @param enabled 是否开启认证和授权
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * 未指定角色时，固定账号由本地认证服务管理。
     */
    @Getter(AccessLevel.NONE)
    @SpringVs(desc = "是否作为本地认证服务端，配置 accounts 后默认开启，其他情况默认关闭。")
    private Boolean server;

    /**
     * 只在未指定认证角色时按账号列表选择本地服务端。
     *
     * @return 当前应用是否作为认证服务端
     */
    public boolean isServer() {
        return server != null ? server : hasFixedAccounts();
    }

    /**
     * 指定应用角色，显式选择客户端时不加载本地固定账号。
     *
     * @param server 是否在本地管理用户与会话
     */
    public void setServer(boolean server) {
        this.server = server;
    }

    /**
     * 面向业务的身份及租户接口前缀，默认直接使用 /sauth。内部服务接口和 OAuth2 路径保持独立。
     */
    @SpringVs(desc = "业务认证接口前缀，例如 /api/v1，默认留空。Nacos HTTP 客户端与认证端保持一致。")
    private String apiPrefix = "";

    /**
     * 在绑定时统一首尾斜杠，保证 MVC、远程调用和管理端调试使用相同的固定路径。
     *
     * @param apiPrefix 应用内的路径前缀，空白或根路径表示不添加前缀
     * @throws IllegalArgumentException 前缀包含空路径段、相对目录或非固定路径字符
     */
    public void setApiPrefix(String apiPrefix) {
        String path = StrUtil.trimToNull(apiPrefix);
        if (path == null || "/".equals(path)) {
            this.apiPrefix = "";
            return;
        }
        path = StrUtil.removeSuffix(StrUtil.removePrefix(path, "/"), "/");
        /*
         * 保留空段以拒绝重复斜杠。禁止将 MVC 通配符、模板变量或 URL 参数带入登录路径。
         */
        for (String part : path.split("/", -1)) {
            if (".".equals(part) || "..".equals(part) || !API_PATH_SEGMENT.matcher(part).matches()) {
                throw new IllegalArgumentException("easy4j.sauth.api-prefix 必须是固定路径，例如 /api/v1");
            }
        }
        this.apiPrefix = "/" + path;
    }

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
     * 指定的会话存储类型，未配置时按账号来源选择。
     */
    @SpringVs(desc = "会话存储，配置 accounts 后默认 jvm-memory，其他情况默认 db。启用 Redis 后可选 redis。")
    private String sessionStorageType;

    /**
     * 固定账号默认把会话保存在本机，其他模式沿用数据库存储。
     *
     * @return 显式指定的类型或当前账号来源的默认类型
     */
    public String getSessionStorageType() {
        if (sessionStorageType != null) return sessionStorageType;
        return hasFixedAccounts() ? "jvm-memory" : "db";
    }

    /**
     * JVM 内存会话的实例级容量上限，达到上限后优先回收过期会话。
     */
    @SpringVs(desc = "单个 JVM 实例最多保留的会话数，仅 jvm-memory 生效，默认 1024。")
    private int sessionMemoryMaxSize = 1024;

    /**
     * 绑定配置时会反复创建属性对象，按应用环境弱引用保存密钥，避免重绑时换钥或阻止环境回收。
     * 手动创建的配置以自身为作用域。同步映射保证并发首次读取只生成一次。
     */
    private static final Map<Object, String> GENERATED_JWT_SECRETS = MapUtil.weakKeyMap();

    /**
     * 保存绑定时的所属环境，避免跨应用读取时误用当前线程所在的环境。
     */
    @Getter(AccessLevel.NONE)
    private transient Environment environment;

    /**
     * 完整绑定和单独绑定认证配置时都使用应用环境作为缺省签名密钥的作用域。
     *
     * @param environment 配置所属应用的环境，绑定完成后在读取密钥前设置
     */
    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    /**
     * JWT 签名和验签密钥。配置 accounts 后，省略此项会按应用环境生成随机密钥，重启后更换。
     * 多实例互验或跨重启验签时请显式配置相同密钥。
     */
    @SpringVs(desc = "JWT 签名和验签密钥，配置 accounts 后缺省时按应用环境随机生成。多实例互验或跨重启验签时应显式配置相同密钥。")
    private String jwtSecret;

    /**
     * 显式配置优先，固定账号使用当前应用的随机密钥，其他模式沿用原有默认值。
     *
     * @return 当前应用实际使用的 JWT 签名及验签密钥
     */
    public String getJwtSecret() {
        if (jwtSecret != null) return jwtSecret;
        if (!hasFixedAccounts()) return DEFAULT_JWT_SECRET;
        /*
         * 仅对缺省值按作用域取密钥，避免显式配置被缓存。RandomUtil 使用 SecureRandom 生成 64 个随机字符。
         */
        Object scope = environment == null ? this : environment;
        return GENERATED_JWT_SECRETS.computeIfAbsent(scope, key -> RandomUtil.randomString(64));
    }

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
     * 配置列表默认启用本地固定账号和内存会话，关闭认证服务注册。显式开关优先。
     * 未配置时按用户来源加载，显式空列表视为配置错误。
     */
    @SpringVs(desc = "固定账号列表，配置后仅允许列表内的账号登录，不使用默认用户表。")
    private List<FixedAccount> accounts;

    /**
     * 判断是否配置了固定账号列表，用于推导开关、会话和签名密钥的默认值。
     * 显式空列表也算已配置，交由本地认证服务在启动时拒绝，避免回退到用户表。
     *
     * @return 绑定了账号列表时为真，与认证开关和服务角色无关
     */
    public boolean hasFixedAccounts() {
        return accounts != null;
    }

    /**
     * 判断当前应用是否应加载本地固定账号。账号内容的有效性由认证模块另行校验。
     *
     * @return 已开启认证、作为本地服务端且配置了固定账号列表时为真
     */
    public boolean useFixedAccounts() {
        return isEnabled() && isServer() && hasFixedAccounts();
    }

    /**
     * 请求拦截器已排除显式认证开关时，只探测扁平配置源中的账号列表，避免每次绑定密码。
     * 已绑定配置的调用方直接使用 {@link #hasFixedAccounts()}。
     *
     * @param sources 当前环境中按优先级排列的配置源
     * @return 存在列表或其下标配置时为真
     */
    public static boolean hasFixedAccounts(Iterable<ConfigurationPropertySource> sources) {
        /*
         * 不能枚举子键的配置源可通过首项对象或登录名定位。固定账号的连续下标由启动时绑定保证。
         */
        for (var source : sources) {
            if (source.getConfigurationProperty(ACCOUNTS_KEY) != null
                    || source.containsDescendantOf(ACCOUNTS_KEY) == ConfigurationPropertyState.PRESENT
                    || source.getConfigurationProperty(FIRST_ACCOUNT) != null
                    || source.getConfigurationProperty(FIRST_USERNAME) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * 固定登录凭据和启停状态，显示名默认取本账号的登录名。认证端按所属环境的当前列表查询，
     * 密码仅供生成账号摘要，禁止在日志中输出配置内容。
     */
    @Getter
    @Setter
    public static class FixedAccount {
        /**
         * 区分大小写的唯一登录名。
         */
        private String username;

        /**
         * 按固定账号原有的匹配规则去掉登录名首尾空格，供身份索引和默认显示名共用。
         *
         * @param username 配置的登录名，缺失时由认证模块统一校验
         */
        public void setUsername(String username) {
            this.username = username == null ? null : StrUtil.trim(username);
        }

        /**
         * 可选的显示名，省略时使用本账号的 username。
         */
        private String usernameCn;

        /**
         * 读取时再推导显示名，避免依赖属性绑定顺序。显式指定的值包括空串均原样保留。
         *
         * @return 显式显示名或当前登录名，二者均未配置时返回空值
         */
        public String getUsernameCn() {
            return ObjectUtil.defaultIfNull(usernameCn, username);
        }

        /**
         * 由 Spring 解析占位符，保留密码中的空格与美元符号。
         */
        private String password;

        /**
         * 仅禁用当前账号。默认允许登录，禁用期间已有令牌也不能通过身份校验。
         */
        @SpringVs(desc = "是否禁用此固定账号，默认 false。配置刷新后下次认证生效。")
        private boolean disabled;
    }

    /**
     * 用户来源，default 使用固定账号列表或内置表，extra 使用外部加载器。
     */
    @SpringVs(desc = "用户来源，default 使用固定账号列表或内置表，extra 使用外部加载器。")
    private String userImplType = "default";

    /**
     * 是否缓存外部权限。内置授权按租户实时查询。
     */
    @SpringVs(desc = "是否缓存外部权限。内置授权按租户实时查询。")
    private boolean cacheAuthority;

    /**
     * 未指定时，固定账号服务不向 Nacos 注册。
     */
    @Getter(AccessLevel.NONE)
    @SpringVs(desc = "是否向 Nacos 注册认证服务，配置 accounts 后默认关闭，其他情况默认开启。")
    private Boolean registerToNacos;

    /**
     * 注册事件和内部 HTTP 接口共用同一个有效开关。
     *
     * @return 是否允许认证服务注册到 Nacos
     */
    public boolean isRegisterToNacos() {
        return registerToNacos != null ? registerToNacos : !hasFixedAccounts();
    }

    /**
     * 设置认证服务的注册开关，与应用自身的服务发现配置相互独立。
     *
     * @param registerToNacos 是否允许向 Nacos 注册认证服务
     */
    public void setRegisterToNacos(boolean registerToNacos) {
        this.registerToNacos = registerToNacos;
    }

    /**
     * 认证扫描包前缀，多个用逗号分隔，默认为启动类所在包。
     */
    @SpringVs(desc = "认证扫描包前缀，多个用逗号分隔，默认为启动类所在包。")
    private String scanPackagePrefix;

    /**
     * 非租户重复登录策略。配置 accounts 后默认 new，其他情况默认 default。
     */
    @SpringVs(desc = "重复登录策略，配置 accounts 后默认 new，其他情况默认 default。可选 default、new、reject、public 或 kick。")
    private String sessionRepeatStrategy;

    /**
     * 固定账号默认每次登录创建独立会话。显式指定 default 时仍复用有效会话。
     *
     * @return 显式指定的策略或当前账号来源的默认策略
     */
    public String getSessionRepeatStrategy() {
        if (sessionRepeatStrategy != null) return sessionRepeatStrategy;
        return hasFixedAccounts() ? "new" : "default";
    }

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
