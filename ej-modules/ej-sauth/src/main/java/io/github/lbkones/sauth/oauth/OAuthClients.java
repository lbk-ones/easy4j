package io.github.lbkones.sauth.oauth;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.sauth.rbac.RbacTables.Application;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 应用注册和授权请求共用的客户端规则。随机源可并发使用，明文密钥仅交给签发调用方。
 * 仅支持服务端保密客户端和精确登记的回调地址，不接受通配符或动态回跳目标。
 */
public final class OAuthClients {
    public static final String PROFILE = "profile";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern SCOPE = Pattern.compile("[A-Za-z0-9_.:/-]{1,128}");
    private static final Set<String> RESERVED = Set.of("state", "code", "error", "iss", "error_description");

    /**
     * 静态规则无需创建实例。
     */
    private OAuthClients() {
    }

    /**
     * 生成 256 位随机数，用于独立签发密钥、授权码和访问令牌。
     *
     * @return 不带填充的 URL 安全字符串
     */
    public static String randomValue() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 为新应用分配标识或为原应用轮换密钥。调用者负责在租户写事务中持久化修改。
     *
     * @param app 当前租户内已锁定的应用
     * @return 只能在本次响应中显示的客户端密钥
     */
    public static String rotate(Application app) {
        if (StrUtil.isBlank(app.getClientId())) {
            app.setClientId("ej_" + UUID.randomUUID().toString().replace("-", ""));
        }
        String secret = randomValue();
        app.setClientSecretHash(DigestUtil.sha256Hex(secret));
        app.setSecretIssuedAt(SystemClock.now());
        return secret;
    }

    /**
     * 对独立生成的高熵密钥摘要做定长比较，不接受未初始化的客户端。
     *
     * @param app 已按标识查到的启用应用
     * @param secret 客户端提交的明文
     * @return 密钥是否匹配
     */
    public static boolean matches(Application app, String secret) {
        return secret != null && secret.length() == 43 && app.getClientSecretHash() != null
                && MessageDigest.isEqual(DigestUtil.sha256Hex(secret).getBytes(StandardCharsets.US_ASCII),
                app.getClientSecretHash().getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * 绑定签发时的密钥、应用和回调信息。轮换密钥或修改授权配置会使旧凭据失效。
     *
     * @param app 持久化的应用
     * @return 客户端配置指纹，不对调用者公开
     */
    public static String binding(Application app) {
        return DigestUtil.sha256Hex(String.join("\n", app.getClientId(), app.getAppCode(),
                app.getClientSecretHash(), app.getRedirectUri(), app.getAllowedScopes()));
    }

    /**
     * 验证绝对 HTTPS 地址。本机开发只允许固定回环主机使用 HTTP，避免 DNS 查询和别名绕过。
     *
     * @param uri 待验证 URI
     * @return 主机、协议、端口及用户信息是否满足要求
     */
    public static boolean secureAddress(URI uri) {
        String host = uri.getHost();
        if (host == null || uri.getRawUserInfo() != null || uri.getPort() > 65535 || uri.getPort() == 0) {
            return false;
        }
        return "https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())
                && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host));
    }

    /**
     * 回调地址需在登记和使用时都通过校验。保留已登记的查询参数，拒绝预置响应字段。
     *
     * @param address 回调地址，空表示未开通授权码模式
     * @return 是否为可以追加授权响应参数的安全地址
     */
    public static boolean validRedirect(String address) {
        if (StrUtil.isBlank(address) || address.length() > 1024 || address.contains("*")) return false;
        try {
            URI uri = URI.create(address);
            if (!secureAddress(uri) || uri.getRawFragment() != null || !uri.toASCIIString().equals(address)) {
                return false;
            }
            if (uri.getRawQuery() != null) {
                for (String pair : uri.getRawQuery().split("[&;]")) {
                    String name = URLDecoder.decode(pair.split("=", 2)[0], StandardCharsets.UTF_8);
                    if (RESERVED.contains(name)) return false;
                }
            }
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * 规范授权范围，以空格分隔并按原顺序去重。调用方先区分未指定范围和显式空范围。
     *
     * @param scopes 非空范围，总长度最多 512 个字符
     * @return 不可歧义拆分的范围字符串
     * @throws EasyException 范围为空、超长或含保留字符
     */
    public static String scopes(String scopes) {
        CheckUtils.checkTrue(StrUtil.isBlank(scopes) || scopes.length() > 512, "请检查应用授权范围");
        var values = new LinkedHashSet<>(Arrays.asList(scopes.trim().split(" +")));
        CheckUtils.checkTrue(values.stream().anyMatch(value -> !SCOPE.matcher(value).matches()), "授权范围格式错误");
        return String.join(" ", values);
    }
}
