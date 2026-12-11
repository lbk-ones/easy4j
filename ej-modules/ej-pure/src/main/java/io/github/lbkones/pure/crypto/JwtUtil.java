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
package io.github.lbkones.pure.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Function;

/**
 * 提供 HS256 JWT 的签名和验证。JSON 解析由上层提供，未经验证的载荷不会返回给调用方。
 */
public final class JwtUtil {
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private static final String HEADER = ENCODER.encodeToString(
            "{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    /**
     * 通过静态入口操作令牌。
     */
    private JwtUtil() {
    }

    /**
     * 对 UTF-8 JSON 载荷生成 HS256 紧凑令牌。
     *
     * @param payload 非空 JSON 字节
     * @param key 非空签名密钥
     * @return 紧凑签名令牌
     */
    public static String signHs256(byte[] payload, byte[] key) {
        String body = HEADER + "." + ENCODER.encodeToString(payload);
        return body + "." + ENCODER.encodeToString(SecureUtil.hmacSha256(key).digest(body));
    }

    /**
     * 固定使用 HS256 验证签名，且仅接受标明 HS256 的头部。
     *
     * @param token 紧凑令牌，可为空
     * @param key 非空签名密钥
     * @param algorithmReader 从已认证的 UTF-8 头部 JSON 提取算法的函数
     * @return 已认证的载荷，令牌格式无效或验证失败时返回 null
     */
    public static byte[] verifyHs256(String token, byte[] key, Function<String, String> algorithmReader) {
        if (token == null) {
            return null;
        }
        int first = token.indexOf('.');
        int last = token.lastIndexOf('.');
        if (first <= 0 || last <= first + 1 || last == token.length() - 1 || token.indexOf('.', first + 1) != last) {
            return null;
        }
        try {
            byte[] signature = DECODER.decode(token.substring(last + 1));
            if (!SecureUtil.hmacSha256(key).verifyDigest(
                    token.substring(0, last).getBytes(StandardCharsets.US_ASCII), signature)) {
                return null;
            }
            String header = new String(DECODER.decode(token.substring(0, first)), StandardCharsets.UTF_8);
            String algorithm;
            try {
                algorithm = algorithmReader.apply(header);
            } catch (RuntimeException malformedHeader) {
                return null;
            }
            return "HS256".equals(algorithm)
                    ? DECODER.decode(token.substring(first + 1, last)) : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
