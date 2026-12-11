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
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Base64;
import java.util.Objects;

/**
 * 提供认证加密及附加认证数据（AAD）处理。普通加密输出依次包含 12 字节 nonce 和带 16 字节认证标签的密文。
 * 实例可并发使用。每个线程最多缓存一个 Cipher，运算前用本次操作的参数重新初始化。
 * JDK 的 ChaCha20-Poly1305 解密使用独立 Cipher，以允许验证同一条密文多次。
 */
public abstract class AeadCipher {
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BYTES = 16;
    private static final ThreadLocal<State> LOCAL = new ThreadLocal<>();

    private final String transformation;
    private final Provider provider;
    private final SecretKeySpec key;
    private final boolean gcm;

    /**
     * 为固定转换和密钥构造认证加密工具。
     *
     * @param transformation JCA 认证加密转换
     * @param provider 指定 Provider，为空时使用 JDK 默认选择规则
     * @param keyAlgorithm JCA 密钥算法名称
     * @param keyBytes 非空密钥字节，在构造时复制
     * @param gcm 是否使用 GCM 参数
     */
    AeadCipher(String transformation, Provider provider, String keyAlgorithm, byte[] keyBytes, boolean gcm) {
        this.transformation = transformation;
        this.provider = provider;
        this.key = new SecretKeySpec(keyBytes, keyAlgorithm);
        this.gcm = gcm;
    }

    /**
     * 获取固定密钥，便于保存新生成的密钥或在另一端恢复加密实例。
     * 返回对象的编码方法提供密钥字节副本，调用方负责保护和清理导出的密钥。
     *
     * @return 当前使用的 JCA 密钥对象
     */
    public SecretKey getSecretKey() {
        return key;
    }

    /**
     * 生成随机 nonce 并对原始字节执行认证加密。
     *
     * @param plaintext 非空明文，可以是空数组
     * @return 包含 nonce、密文和认证标签的新数组
     */
    public byte[] encrypt(byte[] plaintext) {
        return encrypt(plaintext, null);
    }

    /**
     * 生成随机 nonce 并对原始字节和可选 AAD 执行认证加密。
     *
     * @param plaintext 非空明文
     * @param aad 可为空的附加认证数据，解密需提供相同内容
     * @return 包含 nonce、密文和认证标签的新数组
     * @throws CryptoException JCA 加密失败时抛出
     */
    public byte[] encrypt(byte[] plaintext, byte[] aad) {
        Objects.requireNonNull(plaintext, "明文");
        byte[] nonce = new byte[NONCE_BYTES];
        CryptoSupport.random().nextBytes(nonce);
        byte[] output = new byte[Math.addExact(plaintext.length, NONCE_BYTES + TAG_BYTES)];
        System.arraycopy(nonce, 0, output, 0, NONCE_BYTES);
        Cipher cipher = cipher();
        try {
            initialize(cipher, Cipher.ENCRYPT_MODE, nonce, aad);
            cipher.doFinal(plaintext, 0, plaintext.length, output, NONCE_BYTES);
            return output;
        } catch (GeneralSecurityException | RuntimeException failure) {
            LOCAL.remove();
            throw new CryptoException("认证加密失败", failure);
        }
    }

    /**
     * 使用调用方提供的 nonce 生成密文，便于与已有协议互操作。
     *
     * @param plaintext 非空明文
     * @param nonce 非空的 12 字节 nonce，同一密钥下每次加密必须使用不同值
     * @param aad 可为空的附加认证数据
     * @return 密文及认证标签，nonce 由调用方单独保存和传输
     */
    public byte[] encryptWithNonce(byte[] plaintext, byte[] nonce, byte[] aad) {
        requireNonce(nonce);
        return transform(Cipher.ENCRYPT_MODE, plaintext, 0, nonce, aad);
    }

    /**
     * 解密带 nonce 前缀的密文，认证成功后返回明文。
     *
     * @param ciphertext 非空密文，包含 nonce 前缀和认证标签
     * @return 验证后的明文
     */
    public byte[] decrypt(byte[] ciphertext) {
        return decrypt(ciphertext, null);
    }

    /**
     * 使用密文内的 nonce 和指定的 AAD 解密。
     *
     * @param ciphertext 非空密文，包含 nonce 前缀和认证标签
     * @param aad 可为空的附加认证数据，内容必须与加密时一致
     * @return 验证后的明文
     * @throws CryptoException 密文截断或认证失败时抛出
     */
    public byte[] decrypt(byte[] ciphertext, byte[] aad) {
        Objects.requireNonNull(ciphertext, "密文");
        if (ciphertext.length < NONCE_BYTES + TAG_BYTES) {
            throw new CryptoException("认证解密失败");
        }
        return transform(Cipher.DECRYPT_MODE, ciphertext, NONCE_BYTES, ciphertext, aad);
    }

    /**
     * 使用单独保存的 nonce 解密协议中的原始密文。
     *
     * @param ciphertext 非空密文及认证标签
     * @param nonce 非空、12 字节的原始 nonce
     * @param aad 可为空的附加认证数据
     * @return 验证后的明文
     * @throws CryptoException 密文截断或认证失败时抛出
     */
    public byte[] decryptWithNonce(byte[] ciphertext, byte[] nonce, byte[] aad) {
        requireNonce(nonce);
        Objects.requireNonNull(ciphertext, "密文");
        if (ciphertext.length < TAG_BYTES) {
            throw new CryptoException("认证解密失败");
        }
        return transform(Cipher.DECRYPT_MODE, ciphertext, 0, nonce, aad);
    }

    /**
     * 加密 UTF-8 文本并将结果表示为标准 Base64。
     *
     * @param plaintext 非空原始文本
     * @return 包含 nonce 的 Base64 密文
     */
    public String encryptBase64(String plaintext) {
        return encryptBase64(plaintext.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 加密字节并以标准 Base64 输出。
     *
     * @param plaintext 非空明文字节
     * @return 包含 nonce 的 Base64 密文
     */
    public String encryptBase64(byte[] plaintext) {
        return Base64.getEncoder().encodeToString(encrypt(plaintext));
    }

    /**
     * 加密字节并以小写十六进制输出。
     *
     * @param plaintext 非空明文字节
     * @return 包含 nonce 的十六进制密文
     */
    public String encryptHex(byte[] plaintext) {
        return Convert.toHex(encrypt(plaintext));
    }

    /**
     * 解码标准 Base64 并执行认证解密。
     *
     * @param ciphertext 非空 Base64 密文
     * @return 验证后的原始字节
     */
    public byte[] decryptBase64(String ciphertext) {
        return decrypt(Base64.getDecoder().decode(ciphertext));
    }

    /**
     * 解码十六进制密文并执行认证解密。
     *
     * @param ciphertext 非空十六进制密文
     * @return 验证后的原始字节
     */
    public byte[] decryptHex(String ciphertext) {
        return decrypt(Convert.hexToBytes(ciphertext));
    }

    /**
     * 解密带 nonce 前缀的字节密文，并将明文解码为 UTF-8 文本。
     *
     * @param ciphertext 非空字节密文
     * @return 验证后的 UTF-8 文本
     */
    public String decryptStr(byte[] ciphertext) {
        return new String(decrypt(ciphertext), StandardCharsets.UTF_8);
    }

    /**
     * 解密标准 Base64 密文并将明文解码为 UTF-8。
     *
     * @param ciphertext 非空 Base64 密文
     * @return 验证后的 UTF-8 文本
     */
    public String decryptStr(String ciphertext) {
        return new String(decryptBase64(ciphertext), StandardCharsets.UTF_8);
    }

    /**
     * 使用指定的 nonce 和 AAD 处理一段内存数据。
     *
     * @param mode JCA 加密或解密操作
     * @param input 非空输入数组
     * @param offset 输入数据起始位置，跳过输入数组中可能存在的 nonce 前缀
     * @param nonceSource nonce 的字节来源，nonce 从该数组起点读取
     * @param aad 可为空的附加认证数据
     * @return 运算结果
     */
    private byte[] transform(int mode, byte[] input, int offset, byte[] nonceSource, byte[] aad) {
        Objects.requireNonNull(input, "密码运算输入");
        /*
         * JDK ChaCha20-Poly1305 连续初始化相同密钥和 nonce 时会拒绝操作，
         * 即使是重复解密同一条密文。解密独立创建 Cipher，保留验证行为。
         */
        Cipher cipher = !gcm && mode == Cipher.DECRYPT_MODE
                ? CryptoSupport.newCipher(transformation, provider) : cipher();
        try {
            initialize(cipher, mode, nonceSource, aad);
            return cipher.doFinal(input, offset, input.length - offset);
        } catch (GeneralSecurityException | RuntimeException failure) {
            LOCAL.remove();
            throw new CryptoException(mode == Cipher.ENCRYPT_MODE ? "认证加密失败" : "认证解密失败", failure);
        }
    }

    /**
     * 将 nonce 和 AAD 设置到当前密码运算。同一个 Cipher 只由当前线程访问。
     *
     * @param cipher 当前线程使用的 Cipher
     * @param mode JCA 加密或解密操作
     * @param nonceSource nonce 来源，使用前 12 字节
     * @param aad 可为空的附加认证数据
     * @throws GeneralSecurityException Provider 无法初始化当前参数时抛出
     */
    private void initialize(Cipher cipher, int mode, byte[] nonceSource, byte[] aad) throws GeneralSecurityException {
        AlgorithmParameterSpec parameters = gcm ? new GCMParameterSpec(TAG_BYTES * Byte.SIZE, nonceSource, 0, NONCE_BYTES)
                : new IvParameterSpec(nonceSource, 0, NONCE_BYTES);
        cipher.init(mode, key, parameters);
        if (aad != null && aad.length != 0) {
            cipher.updateAAD(aad);
        }
    }

    /**
     * 取得当前线程的 Cipher，转换或 Provider 发生变化时替换。
     *
     * @return 当前认证加密算法的 Cipher
     */
    private Cipher cipher() {
        State state = LOCAL.get();
        if (state == null || state.provider() != provider || !transformation.equals(state.transformation())) {
            state = new State(transformation, provider, CryptoSupport.newCipher(transformation, provider));
            LOCAL.set(state);
        }
        return state.cipher();
    }

    /**
     * 检查调用方提供的独立 nonce 长度。
     *
     * @param nonce 待检查的 nonce
     * @throws IllegalArgumentException nonce 长度不是 12 字节时抛出
     */
    private static void requireNonce(byte[] nonce) {
        if (Objects.requireNonNull(nonce, "nonce").length != NONCE_BYTES) {
            throw new IllegalArgumentException("nonce 长度必须为 12 字节");
        }
    }

    /**
     * 保存当前线程最近使用的密码转换。
     *
     * @param transformation JCA 转换名称
     * @param provider Provider，空值表示默认
     * @param cipher 对应的 Cipher
     */
    private record State(String transformation, Provider provider, Cipher cipher) {
    }
}
