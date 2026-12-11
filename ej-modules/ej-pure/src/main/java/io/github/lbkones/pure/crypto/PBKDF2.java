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

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.util.Objects;

/**
 * 使用 JDK PBKDF2WithHmacSHA256 对口令进行密钥派生。每个口令使用随机盐，
 * 派生参数需与结果一同保存，调用方负责擦除自己持有的口令数组。
 */
public final class PBKDF2 {
    public static final int DEFAULT_ITERATIONS = 600_000;
    public static final int DEFAULT_KEY_BYTES = 32;

    /**
     * 通过静态方法派生密钥。
     */
    private PBKDF2() {
    }

    /**
     * 生成 16 字节随机盐。
     *
     * @return 独立的随机盐数组
     */
    public static byte[] generateSalt() {
        byte[] salt = new byte[16];
        CryptoSupport.random().nextBytes(salt);
        return salt;
    }

    /**
     * 使用默认迭代次数和输出长度派生密钥。
     *
     * @param password 非空口令，调用方在使用后负责清除
     * @param salt 非空且至少 16 字节的盐
     * @return 新的派生密钥字节
     */
    public static byte[] encrypt(char[] password, byte[] salt) {
        return encrypt(password, salt, DEFAULT_ITERATIONS, DEFAULT_KEY_BYTES);
    }

    /**
     * 使用指定参数派生密钥，适用于持久化参数和已有协议互操作。
     *
     * @param password 非空口令，调用方在使用后负责清除
     * @param salt 非空且至少 16 字节的盐
     * @param iterations 正迭代次数
     * @param keyBytes 输出长度，单位为字节，必须为正数
     * @return 新的派生密钥字节
     */
    public static byte[] encrypt(char[] password, byte[] salt, int iterations, int keyBytes) {
        Objects.requireNonNull(password, "口令");
        if (Objects.requireNonNull(salt, "盐").length < 16 || iterations <= 0 || keyBytes <= 0) {
            throw new IllegalArgumentException("PBKDF2 需要至少 16 字节盐、正迭代次数和正输出长度");
        }
        PBEKeySpec parameters = new PBEKeySpec(password, salt, iterations, Math.multiplyExact(keyBytes, Byte.SIZE));
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(parameters).getEncoded();
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("PBKDF2 密钥派生失败", failure);
        } finally {
            parameters.clearPassword();
        }
    }
}
