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
package io.github.lbkones.security.utils;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DeserializationException;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

/**
 * 通过 JJWT 签发和验证当前应用的登录令牌。Jackson 3 只负责 JSON 读写，
 * 签名与时间校验由 JJWT 完成。解析器可并发复用，密钥随应用实例释放。
 *
 * @author bokun.li
 */
@Component
public class JwtUtils {

    private static final Duration LIFETIME = Duration.ofDays(1);
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();
    private static final TypeReference<Map<String, ?>> CLAIMS = new TypeReference<>() {};

    private final SecretKey key;
    private final JwtParser parser;

    /**
     * 解析应用密钥并创建专用解析器，启动时即拒绝不满足签名要求的密钥。
     *
     * @param secret jwt.secret 配置的 Base64 编码密钥，解码后至少 32 字节
     * @throws JwtException 密钥编码无效或长度不足以用于 HMAC
     * @throws IllegalArgumentException 未提供密钥
     */
    public JwtUtils(@Value("${jwt.secret}") String secret) {
        key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
        /*
         * JWT 的签发和过期时间必须是数字，不能复用将长整数写成字符串的业务映射器。
         * 将 Jackson 解析失败交给 JJWT 处理，避免非法报文越过令牌校验边界。
         */
        parser = Jwts.parserBuilder()
                .setSigningKey(key)
                .deserializeJsonWith(bytes -> {
                    try {
                        return JSON.readValue(bytes, CLAIMS);
                    } catch (JacksonException e) {
                        throw new DeserializationException("JWT JSON 格式错误", e);
                    }
                })
                .build();
    }

    /**
     * 为用户签发有效期为一天的 HS256 令牌。
     *
     * @param username 写入 sub 声明的用户名
     * @return 紧凑格式的签名令牌
     * @throws JwtException 无法签名
     */
    public String generateToken(String username) {
        Instant now = Instant.now();
        return Jwts.builder()
                .serializeToJsonWith(JSON::writeValueAsBytes)
                .setSubject(username)
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(now.plus(LIFETIME)))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /**
     * 验证令牌的签名、时效和用户标识。
     *
     * @param token 待校验令牌，可为空
     * @return 仅在令牌有效且包含用户名时返回 true
     */
    public boolean validateToken(String token) {
        try {
            return getUsernameFromToken(token) != null;
        } catch (JwtException | IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * 仅从完成签名和时间校验的令牌读取用户标识。
     *
     * @param token 待验证的签名令牌
     * @return 用户名，缺少 sub 时返回 null
     * @throws JwtException 令牌无效或过期
     * @throws IllegalArgumentException 令牌为空
     */
    public String getUsernameFromToken(String token) {
        return parser.parseClaimsJws(token).getBody().getSubject();
    }
}
