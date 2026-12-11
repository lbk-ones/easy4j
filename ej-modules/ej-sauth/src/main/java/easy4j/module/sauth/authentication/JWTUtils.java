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
package easy4j.module.sauth.authentication;

import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.module.seed.CommonKey;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.crypto.JwtUtil;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 管理登录令牌的声明、HS256 签名和验证。会话查询和有效期判定由认证流程负责。
 *
 * @author bokun.li
 * @date 2025/11/14
 */
public class JWTUtils {

    /**
     * 登录账号
     */
    public static final String JWT_USER_NAME_KEY = "un";

    /**
     * 中文名称
     */
    public static final String JWT_USER_NAME_CN_KEY = "cn";
    public static final String JWT_USER_NAME_EXPIRE_TIME = "exp";
    public static final String JWT_JTI_KEY = "jti";


    /**
     * 生成带登录身份和会话过期时间的 HS256 签名令牌。
     *
     * @param username 登录名
     * @param userNameCn 用户显示名称，可为空
     * @param expireTime 会话过期时间戳，单位为毫秒
     * @param signSecret 签名密钥，空白时读取系统配置
     * @return 签名后的紧凑令牌
     */
    public static String genJwtToken(String username, String userNameCn, long expireTime, String signSecret) {
        if (StrUtil.isBlank(signSecret)) {
            signSecret = Easy4j.getProperty(Easy4j.getEjSysPropertyName(EjSysProperties::getJwtSecret), "Unknown");
        }
        Map<String, Object> claims = new HashMap<>();
        claims.put(JWT_USER_NAME_KEY, username);
        claims.put(JWT_USER_NAME_CN_KEY, userNameCn);
        claims.put(JWT_USER_NAME_EXPIRE_TIME, expireTime);
        claims.put(JWT_JTI_KEY, CommonKey.gennerString());
        return JwtUtil.signHs256(JacksonUtil.toBytes(claims), signSecret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 验证令牌格式和签名。
     *
     * @param token 待验证令牌，可为空
     * @param signSecret 签名密钥，空白时读取系统配置
     * @return 令牌格式正确且签名有效时为 true
     */
    public static boolean verify(String token, String signSecret) {
        return verifiedPayload(token, signSecret) != null;
    }

    /**
     * 读取已通过签名验证的声明，待验证令牌不会用于查询用户。
     *
     * @param token 签名令牌，可为空
     * @return 已验证声明，失败时返回空映射
     */
    public static Map<String, Object> readVerifiedClaims(String token) {
        byte[] payload = verifiedPayload(token, null);
        if (payload == null) {
            return Map.of();
        }
        try {
            Map<String, Object> claims = JacksonUtil.toMap(
                    new String(payload, StandardCharsets.UTF_8), String.class, Object.class);
            return claims == null ? Map.of() : claims;
        } catch (RuntimeException malformedClaims) {
            return Map.of();
        }
    }

    /**
     * 使用指定密钥验证，缺省时沿用当前系统配置。
     *
     * @param token 签名令牌，可为空
     * @param secret 签名密钥，可为空
     * @return 已验证的载荷，失败时返回 null
     */
    private static byte[] verifiedPayload(String token, String secret) {
        if (StrUtil.isBlank(secret)) {
            secret = Easy4j.getProperty(Easy4j.getEjSysPropertyName(EjSysProperties::getJwtSecret), "Unknown");
        }
        return JwtUtil.verifyHs256(token, secret.getBytes(StandardCharsets.UTF_8),
                header -> JacksonUtil.parseObject(header).path("alg").asText());
    }

}
