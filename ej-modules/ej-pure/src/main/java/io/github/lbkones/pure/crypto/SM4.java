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

/**
 * 通过可选 BC Provider 提供 SM4-GCM 认证加密，使用 128 位密钥和 96 位 nonce。
 */
public final class SM4 extends AeadCipher {
    /**
     * 使用指定的 128 位密钥构造 SM4-GCM 工具。
     *
     * @param key 非空 16 字节密钥，在构造时复制
     * @throws CryptoException 缺少可选 BC Provider 时抛出
     */
    public SM4(byte[] key) {
        super("SM4/GCM/NoPadding", BouncyCastleSupport.provider(), "SM4", KeyUtil.requireLength(key, 16, "SM4"), true);
    }
}
