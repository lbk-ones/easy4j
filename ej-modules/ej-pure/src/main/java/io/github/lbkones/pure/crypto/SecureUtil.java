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

import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;

/**
 * 提供与 Hutool 命名相近的密码学常用入口。默认对称加密使用带认证的 AES-GCM，
 * 默认 RSA 加密使用 OAEP。
 */
public final class SecureUtil {
    /**
     * 通过静态方法使用密码学工具。
     */
    private SecureUtil() {
    }

    /**
     * 生成随机 AES-256 密钥并创建加密工具。
     *
     * @return 可并发复用的 AES-GCM 工具
     */
    public static AES aes() {
        return aes(KeyUtil.generateKey("AES").getEncoded());
    }

    /**
     * 使用调用方提供的密钥创建 AES-GCM 工具。
     *
     * @param key 16、24 或 32 字节密钥，构造时复制
     * @return 可并发复用的加密工具
     */
    public static AES aes(byte[] key) {
        return new AES(key);
    }

    /**
     * 使用调用方密钥创建 ChaCha20-Poly1305 工具。
     *
     * @param key 非空 32 字节密钥
     * @return 可并发复用的加密工具
     */
    public static ChaCha20Poly1305 chaCha20Poly1305(byte[] key) {
        return new ChaCha20Poly1305(key);
    }

    /**
     * 生成 RSA-2048 密钥对并创建 OAEP 加解密工具。
     *
     * @return 包含公钥与私钥的 RSA 实例
     */
    public static RSA rsa() {
        return new RSA();
    }

    /**
     * 使用已有 RSA 密钥创建 OAEP 加解密工具。
     *
     * @param privateKey RSA 私钥，可为空
     * @param publicKey RSA 公钥，可为空
     * @return 使用 OAEP SHA-256 的 RSA 实例
     */
    public static RSA rsa(PrivateKey privateKey, PublicKey publicKey) {
        return new RSA(privateKey, publicKey);
    }

    /**
     * 取得可复用的 MD5 兼容性摘要工具。
     *
     * @return MD5 摘要工具
     */
    public static Digester md5() {
        return DigestUtil.md5();
    }

    /**
     * 计算 UTF-8 文本的小写十六进制 MD5 摘要。
     *
     * @param text 非空原始文本
     * @return 摘要文本
     */
    public static String md5(String text) {
        return DigestUtil.md5Hex(text);
    }

    /**
     * 取得可复用的 SHA-256 摘要工具。
     *
     * @return SHA-256 摘要工具
     */
    public static Digester sha256() {
        return DigestUtil.sha256();
    }

    /**
     * 计算 UTF-8 文本的小写十六进制 SHA-256 摘要。
     *
     * @param text 非空原始文本
     * @return 摘要文本
     */
    public static String sha256(String text) {
        return DigestUtil.sha256Hex(text);
    }

    /**
     * 使用固定密钥计算并验证 HMAC-SHA256。
     *
     * @param key 非空 HMAC 密钥，构造时复制
     * @return 可并发复用的 HMAC 工具
     */
    public static HMac hmacSha256(byte[] key) {
        return new HMac(HmacAlgorithm.HmacSHA256, key);
    }

    /**
     * 创建指定算法的 HMAC 工具。
     *
     * @param algorithm 非空 HMAC 算法
     * @param key 非空 HMAC 密钥，构造时复制
     * @return 可并发复用的 HMAC 工具
     */
    public static HMac hmac(HmacAlgorithm algorithm, byte[] key) {
        return new HMac(algorithm, key);
    }

    /**
     * 为指定算法和密钥对创建数字签名工具。
     *
     * @param algorithm 非空签名算法
     * @param keys 非空密钥对
     * @return 可并发复用的签名和验签工具
     */
    public static Sign sign(SignAlgorithm algorithm, KeyPair keys) {
        return new Sign(algorithm, keys);
    }

    /**
     * 使用 JDK 摘要比较函数校验认证码，比较耗时不取决于首个不同字节的位置。
     *
     * @param actual 已计算值，可为空
     * @param expected 预期值，可为空
     * @return 两个参数均非空且相同才返回 true
     */
    public static boolean constantTimeEquals(byte[] actual, byte[] expected) {
        return expected != null && actual != null && MessageDigest.isEqual(expected, actual);
    }
}
