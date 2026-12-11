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

import io.github.lbkones.pure.bean.Convert;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.util.Objects;

/**
 * 使用固定密钥计算 HMAC。实例可跨线程共享，数组入口每个线程最多缓存一个已初始化的 Mac，
 * 以便相同实例的后续调用复用密钥初始化。流式入口使用独立 Mac。
 */
public final class HMac {
    private static final ThreadLocal<State> LOCAL = new ThreadLocal<>();

    private final String algorithm;
    private final SecretKeySpec key;
    private final Provider provider;

    /**
     * 为指定算法设置密钥。
     *
     * @param algorithm 非空 HMAC 算法
     * @param key 非空密钥字节，构造时复制
     */
    public HMac(HmacAlgorithm algorithm, byte[] key) {
        this(Objects.requireNonNull(algorithm, "HMAC 算法").getValue(), key);
    }

    /**
     * 为 JCA HMAC 算法配置密钥。HmacSM3 由可选 BC 实现。
     *
     * @param algorithm 非空 JCA 算法名称
     * @param key 非空且非零长度的密钥，构造时复制
     */
    public HMac(String algorithm, byte[] key) {
        this.algorithm = Objects.requireNonNull(algorithm, "HMAC 算法");
        this.key = new SecretKeySpec(key, algorithm);
        provider = "HmacSM3".equalsIgnoreCase(algorithm) ? BouncyCastleSupport.provider() : null;
    }

    /**
     * 计算原始字节上的 HMAC。
     *
     * @param data 非空原始字节
     * @return 新的认证码数组
     */
    public byte[] digest(byte[] data) {
        Objects.requireNonNull(data, "HMAC 输入");
        State state = LOCAL.get();
        if (state == null || key != state.key()) {
            state = new State(key, newMac());
            LOCAL.set(state);
        }
        try {
            return state.mac().doFinal(data);
        } catch (RuntimeException failure) {
            LOCAL.remove();
            throw failure;
        }
    }

    /**
     * 按 UTF-8 编码文本后计算 HMAC。
     *
     * @param data 非空输入文本
     * @return 新的认证码数组
     */
    public byte[] digest(String data) {
        return digest(data, StandardCharsets.UTF_8);
    }

    /**
     * 按指定字符集编码文本后计算 HMAC。
     *
     * @param data 非空输入文本
     * @param charset 非空字符集
     * @return 新的认证码数组
     */
    public byte[] digest(String data, Charset charset) {
        return digest(data.getBytes(charset));
    }

    /**
     * 从当前位置读取流并计算 HMAC。
     *
     * @param input 非空源流，调用方负责关闭
     * @return 新的认证码数组
     */
    public byte[] digest(InputStream input) {
        Mac mac = newMac();
        CryptoSupport.read(input, mac::update);
        return mac.doFinal();
    }

    /**
     * 计算字节数据的小写十六进制 HMAC。
     *
     * @param data 非空原始字节
     * @return 认证码的十六进制文本
     */
    public String digestHex(byte[] data) {
        return Convert.toHex(digest(data));
    }

    /**
     * 计算 UTF-8 文本的小写十六进制 HMAC。
     *
     * @param data 非空输入文本
     * @return 认证码的十六进制文本
     */
    public String digestHex(String data) {
        return Convert.toHex(digest(data));
    }

    /**
     * 按 JDK 摘要比较规则比较两个已经计算的认证码。
     *
     * @param digest 已计算的认证码，可为空
     * @param expected 预期认证码，可为空
     * @return 两个认证码均非空且一致时返回 true
     */
    public boolean verify(byte[] digest, byte[] expected) {
        return SecureUtil.constantTimeEquals(digest, expected);
    }

    /**
     * 计算输入数据的认证码并与预期码比较。
     *
     * @param data 非空原始字节
     * @param expected 预期认证码，可为空
     * @return 计算值与预期值一致时返回 true
     */
    public boolean verifyDigest(byte[] data, byte[] expected) {
        return expected != null && verify(digest(data), expected);
    }

    /**
     * 初始化独立的 JCA Mac。
     *
     * @return 使用当前密钥初始化的 Mac
     */
    private Mac newMac() {
        try {
            Mac mac = provider == null ? Mac.getInstance(algorithm) : Mac.getInstance(algorithm, provider);
            mac.init(key);
            return mac;
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法初始化 HMAC 算法 " + algorithm, failure);
        }
    }

    /**
     * 保存线程最近使用的一个密钥及其已初始化的 Mac。
     *
     * @param key 已初始化的密钥标识
     * @param mac 对应的 Mac
     */
    private record State(SecretKeySpec key, Mac mac) {
    }
}
