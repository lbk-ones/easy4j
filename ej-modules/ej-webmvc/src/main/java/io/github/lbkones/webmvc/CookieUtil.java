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
package io.github.lbkones.webmvc;

import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Cookie 工具类：设置、获取、删除、支持HttpOnly/SameSite/Secure
 */
public class CookieUtil {

    /**
     * 设置Cookie
     *
     * @param response 响应
     * @param name     cookie名
     * @param value    cookie值
     * @param maxAge   过期时间 秒；-1=浏览器关闭失效，0=删除
     * @param path     路径 默认 /
     * @param domain   域名
     * @param httpOnly 是否仅http不可js读取
     * @param secure   是否仅https传输
     * @param sameSite SameSite 值：Lax/Strict/None
     */
    public static void setCookie(HttpServletResponse response,
                                 String name,
                                 String value,
                                 int maxAge,
                                 String path,
                                 String domain,
                                 boolean httpOnly,
                                 boolean secure,
                                 String sameSite) {
        StringBuilder sb = new StringBuilder();
        String encode = URLEncoder.encode(value, StandardCharsets.UTF_8);
        sb.append(name).append("=").append(encode);
        // 路径
        if (StrUtil.isNotBlank(path)) {
            sb.append("; Path=").append(path);
        } else {
            sb.append("; Path=/");
        }
        // 小于0 则代表是会话期cookie 关掉浏览器cookie就清除
        if (maxAge >= 0) {
            // 过期时间
            sb.append("; Max-Age=").append(maxAge);
        }
        // 域名
        if (StrUtil.isNotBlank(domain)) {
            sb.append("; Domain=").append(domain);
        }
        // HttpOnly
        if (httpOnly) {
            sb.append("; HttpOnly");
        }
        // Secure
        if (secure) {
            sb.append("; Secure");
        }
        // SameSite
        if (StrUtil.isNotBlank(sameSite)) {
            sb.append("; SameSite=").append(sameSite);
        }
        response.addHeader("Set-Cookie", sb.toString());
    }

    /**
     * 重载：常用默认配置
     * SameSite=Lax，path=/，无域名
     * SameSite=Lax:
     * 跨站 GET 跳转、链接点击、首页跳转 → 允许带 Cookie
     * 跨站 POST / 接口请求 / 表单提交 / AJAX → 禁止带 Cookie
     */
    public static void setCookie(HttpServletResponse response,
                                 String name,
                                 String value,
                                 int maxAge,
                                 boolean httpOnly,
                                 boolean secure) {
        setCookie(response, name, value, maxAge, "/", null, httpOnly, secure, "Lax");
    }

    /**
     * 获取Cookie值
     */
    public static String getCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null || cookies.length == 0) {
            return null;
        }
        String value = null;
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                if (StrUtil.isBlank(value)) {
                    value = URLDecoder.decode(cookie.getValue(), StandardCharsets.UTF_8);
                }
            }
        }
        return value;
    }

    /**
     * 删除Cookie
     */
    public static void removeCookie(HttpServletResponse response, String name) {
        // Max-Age=0 立即失效
        setCookie(response, name, "", 0, "/", null, true, false, "Lax");
    }

    /**
     * 删除指定域名路径的Cookie
     */
    public static void removeCookie(HttpServletResponse response, String name, String path, String domain) {
        setCookie(response, name, "", 0, path, domain, true, false, "Lax");
    }


    // ========== 业务常用快捷方法 ==========

    /**
     * 设置登录Token Cookie（HttpOnly 推荐）
     *
     * @param maxAge 秒
     */
    public static void setTokenCookie(HttpServletResponse response, String cookieName, String token, int maxAge) {
        // 本地开发secure=false；生产HTTPS改为true
        setCookie(response, cookieName, token, maxAge, true, false);
    }

    /**
     * 清除登录Token Cookie
     */
    public static void clearTokenCookie(HttpServletResponse response, String cookieName) {
        removeCookie(response, cookieName);
    }
}