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

import java.util.Objects;

/**
 * 基于 JDK AES-GCM 的认证加密。随机 nonce 模式下，同一密钥累计最多用于 2 的 32 次方条消息。
 */
public final class AES extends AeadCipher {
    /**
     * 使用 128、192 或 256 位 AES 密钥。
     *
     * @param key 16、24 或 32 字节密钥，在构造时复制
     */
    public AES(byte[] key) {
        super("AES/GCM/NoPadding", null, "AES", requireKey(key), true);
    }

    /**
     * 校验 AES 的标准密钥长度。
     *
     * @param key 非空密钥
     * @return 通过校验的密钥
     * @throws IllegalArgumentException 密钥长度不合法时抛出
     */
    private static byte[] requireKey(byte[] key) {
        int size = Objects.requireNonNull(key, "AES 密钥").length;
        if (size != 16 && size != 24 && size != 32) {
            throw new IllegalArgumentException("AES 密钥长度必须为 16、24 或 32 字节");
        }
        return key;
    }
}
