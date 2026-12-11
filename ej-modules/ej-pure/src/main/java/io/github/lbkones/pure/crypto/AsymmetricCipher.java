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

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Base64;
import java.util.Objects;

/**
 * 提供公钥加密和私钥解密。可只提供一端密钥，实际调用相应方法时校验密钥是否存在。
 * 实例可并发使用，每个线程最多缓存一个非对称 Cipher。
 */
public abstract class AsymmetricCipher {
    private static final ThreadLocal<State> LOCAL = new ThreadLocal<>();

    private final String transformation;
    private final Provider provider;
    private final AlgorithmParameterSpec parameters;
    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final boolean rsa;

    /**
     * 保存由算法子类确定的密码转换、参数和密钥。
     *
     * @param transformation JCA 密码转换
     * @param provider 指定 Provider，可为空
     * @param parameters JCA 算法参数，可为空
     * @param privateKey 用于解密的私钥，可为空
     * @param publicKey 用于加密的公钥，可为空
     */
    AsymmetricCipher(String transformation, Provider provider, AlgorithmParameterSpec parameters,
                     PrivateKey privateKey, PublicKey publicKey) {
        if (privateKey == null && publicKey == null) {
            throw new IllegalArgumentException("需要至少提供一端密钥");
        }
        this.transformation = transformation;
        this.provider = provider;
        this.parameters = parameters;
        this.privateKey = privateKey;
        this.publicKey = publicKey;
        this.rsa = transformation.startsWith("RSA/");
    }

    /**
     * 获取示例或调用方提供的公钥。
     *
     * @return 用于加密的公钥，未提供时返回 null
     */
    public PublicKey getPublicKey() {
        return publicKey;
    }

    /**
     * 获取生成或导入的私钥，使用方负责保护此密钥。
     *
     * @return 用于解密的私钥，未提供时返回 null
     */
    public PrivateKey getPrivateKey() {
        return privateKey;
    }

    /**
     * 使用公钥加密单次输入。
     *
     * @param plaintext 非空明文，长度须符合所选算法
     * @return 加密后的字节数组
     * @throws CryptoException 缺少公钥、输入过长或密码运算失败时抛出
     */
    public byte[] encrypt(byte[] plaintext) {
        return transform(Cipher.ENCRYPT_MODE, publicKey, plaintext);
    }

    /**
     * 使用私钥解密单次输入。
     *
     * @param ciphertext 非空密文
     * @return 解密后的字节数组
     * @throws CryptoException 缺少私钥或解密失败时抛出
     */
    public byte[] decrypt(byte[] ciphertext) {
        return transform(Cipher.DECRYPT_MODE, privateKey, ciphertext);
    }

    /**
     * 按 UTF-8 编码文本并加密，以 Base64 表示密文。
     *
     * @param plaintext 非空明文文本
     * @return 标准 Base64 密文
     */
    public String encryptBase64(String plaintext) {
        return Base64.getEncoder().encodeToString(encrypt(plaintext.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * 解码并解密标准 Base64 密文，将明文解释为 UTF-8 格式。
     *
     * @param ciphertext 非空 Base64 密文
     * @return UTF-8 明文文本
     */
    public String decryptStr(String ciphertext) {
        return new String(decrypt(Base64.getDecoder().decode(ciphertext)), StandardCharsets.UTF_8);
    }

    /**
     * 使用当前密钥和算法参数完成运算。RSA 在相同实例及操作模式下复用已初始化的 Cipher。
     *
     * @param mode JCA 加密或解密操作
     * @param key 对应模式的公钥或私钥
     * @param data 非空运算输入
     * @return 运算结果字节
     */
    private byte[] transform(int mode, Key key, byte[] data) {
        Objects.requireNonNull(data, "密码运算输入");
        if (key == null) {
            throw new CryptoException(mode == Cipher.ENCRYPT_MODE ? "缺少加密公钥" : "缺少解密私钥");
        }
        State state = LOCAL.get();
        if (state == null || state.provider != provider || !transformation.equals(state.transformation)) {
            state = new State(transformation, provider, CryptoSupport.newCipher(transformation, provider));
            LOCAL.set(state);
        }
        Cipher cipher = state.cipher;
        try {
            /*
             * RSA 的 doFinal 在成功后恢复初始化状态，Provider 会为下一次加密取得新的填充随机数。
             * 其他算法继续逐次初始化，任意运算失败都会丢弃线程缓存。
             */
            if (!rsa || state.initializedFor != this || state.mode != mode) {
                if (parameters == null) {
                    cipher.init(mode, key, CryptoSupport.random());
                } else {
                    cipher.init(mode, key, parameters, CryptoSupport.random());
                }
                state.initializedFor = this;
                state.mode = mode;
            }
            return cipher.doFinal(data);
        } catch (GeneralSecurityException | RuntimeException failure) {
            LOCAL.remove();
            throw new CryptoException(mode == Cipher.ENCRYPT_MODE ? "非对称加密失败" : "非对称解密失败", failure);
        }
    }

    /**
     * 保存每个线程最近用过的非对称 Cipher。
     *
     */
    private static final class State {
        private final String transformation;
        private final Provider provider;
        private final Cipher cipher;
        private AsymmetricCipher initializedFor;
        private int mode;

        /**
         * 保存未初始化的非对称 Cipher。
         *
         * @param transformation JCA 密码转换
         * @param provider Provider，空值表示默认
         * @param cipher 对应的 Cipher
         */
        private State(String transformation, Provider provider, Cipher cipher) {
            this.transformation = transformation;
            this.provider = provider;
            this.cipher = cipher;
        }
    }
}
