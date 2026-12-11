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
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.security.SecureRandom;
import java.util.Objects;

/**
 * 提供包内共用的随机数和 Cipher 构造操作。随机源由 JDK 安全随机实现管理。
 */
final class CryptoSupport {
    /**
     * 通过包内静态函数使用密码学支持。
     */
    private CryptoSupport() {
    }

    /**
     * 惰性缓存同一个可并发使用的安全随机源。
     */
    private static final class RandomHolder {
        private static final SecureRandom RANDOM = new SecureRandom();
    }

    /**
     * 获取 JDK 安全随机源。
     *
     * @return 可共享的安全随机源
     */
    static SecureRandom random() {
        return RandomHolder.RANDOM;
    }

    /**
     * 按转换名称和 Provider 创建密码运算器。
     *
     * @param transformation JCA 转换名称
     * @param provider 指定 Provider，为空时沿用 JDK 默认选择规则
     * @return 新建的 Cipher
     */
    static Cipher newCipher(String transformation, Provider provider) {
        try {
            return provider == null ? Cipher.getInstance(transformation)
                    : Cipher.getInstance(transformation, provider);
        } catch (GeneralSecurityException failure) {
            throw new CryptoException("无法创建密码算法 " + transformation, failure);
        }
    }

    /**
     * 顺序读取输入，并在整个读取过程中复用同一个缓冲区。
     *
     * @param input 非空输入流，调用方负责关闭
     * @param consumer 按实际长度消费每个缓冲片段
     * @throws CryptoException 流读取失败时抛出
     */
    static void read(InputStream input, ChunkConsumer consumer) {
        Objects.requireNonNull(input, "输入流");
        byte[] buffer = new byte[8192];
        try {
            int length;
            while ((length = input.read(buffer)) != -1) {
                if (length == 0) {
                    int next = input.read();
                    if (next == -1) {
                        break;
                    }
                    buffer[0] = (byte) next;
                    length = 1;
                }
                consumer.accept(buffer, 0, length);
            }
        } catch (IOException failure) {
            throw new CryptoException("读取密码运算的输入流失败", failure);
        }
    }

    /**
     * 表示可重复接收原始字节片段的同步操作。
     */
    @FunctionalInterface
    interface ChunkConsumer {
        /**
         * 消费本次缓冲片段，返回后缓冲区将被覆盖。
         *
         * @param bytes 共享读缓冲区
         * @param offset 片段起始索引
         * @param length 有效字节数
         */
        void accept(byte[] bytes, int offset, int length);
    }
}
