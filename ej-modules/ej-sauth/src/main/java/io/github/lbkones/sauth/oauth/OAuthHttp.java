package io.github.lbkones.sauth.oauth;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * OAuth2 端点共用的 HTTP 输入边界。只接受单值字段和唯一认证头，区分浏览器会话与服务端客户端认证。
 * 不使用 Servlet 合并后的查询参数和表单参数，避免两处重复传入凭据。
 */
final class OAuthHttp {
    private static final int LIMIT = 16 * 1024;
    private static final String COOKIE = "EJ_SSO";
    private static final Set<String> LOCAL = Set.of("localhost", "127.0.0.1", "::1", "[::1]", "0:0:0:0:0:0:0:1");

    /**
     * 仅提供无状态的输入处理。
     */
    private OAuthHttp() {
    }

    /**
     * 除本机开发外强制使用安全连接，不能由任意转发头切换传输策略。
     *
     * @param request 容器已解析的实际请求
     * @throws OAuthFailure 明文连接且主机和对端并非同时为回环地址
     */
    static void requireTls(HttpServletRequest request) {
        if (!request.isSecure() && !(LOCAL.contains(request.getServerName()) && LOCAL.contains(request.getRemoteAddr()))) {
            throw new OAuthFailure(400, "https_required");
        }
    }

    /**
     * 浏览器写操作要求自定义头和同源来源，拒绝跨站表单及不同端口的来源。
     *
     * @param request 登录或退出请求
     * @throws OAuthFailure 非本应用发出的浏览器请求
     */
    static void sameOrigin(HttpServletRequest request) {
        String site = request.getHeader(SysConstant.SEC_FETCH_SITE);
        if (!"1".equals(request.getHeader("X-Easy4j-SSO")) || site != null && !"same-origin".equals(site)) {
            throw new OAuthFailure(403, "access_denied");
        }
        String origin = request.getHeader("Origin");
        if (origin == null) return;
        try {
            var uri = URI.create(origin);
            int port = uri.getPort() < 0 ? (request.isSecure() ? 443 : 80) : uri.getPort();
            if (!request.getScheme().equalsIgnoreCase(uri.getScheme())
                    || !request.getServerName().equalsIgnoreCase(uri.getHost())
                    || port != request.getServerPort()) {
                throw new OAuthFailure(403, "access_denied");
            }
        } catch (IllegalArgumentException malformed) {
            throw new OAuthFailure(403, "access_denied");
        }
    }

    /**
     * 只从表单正文读取服务端请求，不允许 POST 查询串或超长输入。
     *
     * @param request 当前请求，输入流由容器管理
     * @return 严格解码后的表单
     * @throws IOException 读取正文失败
     * @throws OAuthFailure 内容类型或长度无效
     */
    static Map<String, String> form(HttpServletRequest request) throws IOException {
        String media = request.getContentType();
        if (request.getQueryString() != null || media == null
                || !"application/x-www-form-urlencoded".equalsIgnoreCase(media.split(";", 2)[0].trim())) {
            throw new OAuthFailure(400, "invalid_request");
        }
        byte[] data = request.getInputStream().readNBytes(LIMIT + 1);
        if (data.length > LIMIT) throw new OAuthFailure(413, "invalid_request");
        return parse(new String(data, StandardCharsets.UTF_8));
    }

    /**
     * 使用 UTF-8 解析一组字段，先解码字段名再去重。
     *
     * @param encoded 查询串或表单原文，允许为空
     * @return 保持字段顺序的单值映射
     * @throws OAuthFailure 参数重复、格式不正确或超出长度上限
     */
    static Map<String, String> parse(String encoded) {
        if (encoded == null || encoded.isEmpty()) return Map.of();
        if (encoded.length() > LIMIT) throw new OAuthFailure(400, "invalid_request");
        var result = new LinkedHashMap<String, String>();
        try {
            for (String pair : encoded.split("&")) {
                int separator = pair.indexOf('=');
                if (separator <= 0 || result.size() >= 32) throw new OAuthFailure(400, "invalid_request");
                String name = URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8);
                String value = URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
                if (result.putIfAbsent(name, value) != null) throw new OAuthFailure(400, "invalid_request");
            }
            return result;
        } catch (IllegalArgumentException invalid) {
            throw new OAuthFailure(400, "invalid_request");
        }
    }

    /**
     * 读取必填参数并限制解码后的字符数。
     *
     * @param params 表单或查询参数
     * @param name 字段名
     * @param max 允许的最大长度
     * @return 未去除空格的原值，确保密码和回调原样参与校验
     * @throws OAuthFailure 字段缺失、空白或超长
     */
    static String required(Map<String, String> params, String name, int max) {
        String value = params.get(name);
        if (StrUtil.isBlank(value) || value.length() > max) throw new OAuthFailure(400, "invalid_request");
        return value;
    }

    /**
     * 获取可选的正整数租户编号，未选择时由认证入口验证是否只有一个可用租户。
     *
     * @param params 当前请求参数
     * @return 租户编号，未指定时为空
     * @throws OAuthFailure 编号不合法
     */
    static Long tenant(Map<String, String> params) {
        String raw = params.get("tenant_id");
        if (StrUtil.isBlank(raw)) return null;
        try {
            long tenant = Long.parseLong(raw);
            if (tenant <= 0) throw new OAuthFailure(400, "invalid_request");
            return tenant;
        } catch (NumberFormatException invalid) {
            throw new OAuthFailure(400, "invalid_request");
        }
    }

    /**
     * 验证认证头唯一性，区分资源持有者凭据与保密客户端凭据。
     *
     * @param request 当前请求
     * @param bearer 是否读取访问令牌，否时要求 Basic
     * @return 去除方案名的凭据原文
     * @throws OAuthFailure 缺失、重复、超长或方案不符
     */
    static String authorization(HttpServletRequest request, boolean bearer) {
        var values = request.getHeaders("Authorization");
        String value = values.hasMoreElements() ? values.nextElement() : null;
        String prefix = bearer ? "Bearer " : "Basic ";
        if (value == null || values.hasMoreElements() || value.length() > 1024
                || !value.regionMatches(true, 0, prefix, 0, prefix.length())) {
            throw new OAuthFailure(401, bearer ? "invalid_token" : "invalid_client");
        }
        return value.substring(prefix.length());
    }

    /**
     * 按保密客户端 Basic 方案解析账号与密钥。凭据只用于本次认证，不写日志。
     *
     * @param request 当前令牌、内省或撤销请求
     * @return 客户端标识及密钥
     * @throws OAuthFailure 认证头或编码不合法
     */
    static String[] basic(HttpServletRequest request) {
        try {
            byte[] bytes = Base64.getDecoder().decode(authorization(request, false));
            String pair = new String(bytes, StandardCharsets.US_ASCII);
            int colon = pair.indexOf(':');
            if (colon < 1) throw new OAuthFailure(401, "invalid_client");
            return new String[]{URLDecoder.decode(pair.substring(0, colon), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(colon + 1), StandardCharsets.UTF_8)};
        } catch (IllegalArgumentException malformed) {
            throw new OAuthFailure(401, "invalid_client");
        }
    }

    /**
     * 只读取专属 Cookie，重名时拒绝推断优先级。
     *
     * @param request 当前浏览器请求
     * @return 登录会话标识，无 Cookie 时为空
     * @throws OAuthFailure 存在歧义的会话标识
     */
    static String session(HttpServletRequest request) {
        String key = null;
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if (!COOKIE.equals(cookie.getName())) continue;
            if (key != null) throw new OAuthFailure(400, "invalid_request");
            key = cookie.getValue();
        }
        return key;
    }

    /**
     * 设置仅本域、仅 OAuth2 子路径可用的会话 Cookie，支持应用部署在非根路径。
     *
     * @param request 用于判断实际安全连接和上下文路径
     * @param response 当前浏览器响应
     * @param key 已验证的会话标识，空值表示清除
     */
    static void cookie(HttpServletRequest request, HttpServletResponse response, String key) {
        var cookie = new Cookie(COOKIE, key == null ? "" : key);
        cookie.setPath(request.getContextPath() + "/oauth2");
        cookie.setHttpOnly(true);
        cookie.setSecure(request.isSecure());
        cookie.setAttribute("SameSite", "Lax");
        if (key == null) cookie.setMaxAge(0);
        response.addCookie(cookie);
    }
}
