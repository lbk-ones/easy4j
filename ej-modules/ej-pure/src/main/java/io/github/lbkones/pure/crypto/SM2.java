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
import java.security.PrivateKey;
import java.security.PublicKey;

/**
 * 使用可选 BC Provider 提供 SM2 加解密及 SM3withSM2 签名。
 * 加密输出采用 BC 的 SM2 Cipher 默认点编码和 C1C2C3 排列。
 */
public final class SM2 extends AsymmetricCipher {
    private final Sign signature;

    /**
     * 生成 sm2p256v1 密钥对。
     */
    public SM2() {
        this(KeyUtil.generateKeyPair("SM2"));
    }

    /**
     * 使用调用方提供的 SM2 密钥对。
     *
     * @param keys 非空 SM2 密钥对
     */
    public SM2(KeyPair keys) {
        this(keys.getPrivate(), keys.getPublic());
    }

    /**
     * 使用已有的 SM2 密钥。
     *
     * @param privateKey 用于解密或签名的 SM2 私钥，可为空
     * @param publicKey 用于加密或验签的 SM2 公钥，可为空
     */
    public SM2(PrivateKey privateKey, PublicKey publicKey) {
        super("SM2", BouncyCastleSupport.provider(), null, privateKey, publicKey);
        signature = new Sign(SignAlgorithm.SM3withSM2, privateKey, publicKey);
    }

    /**
     * 使用 BC 的默认 SM2 用户标识生成签名。
     *
     * @param data 非空原始数据
     * @return DER 编码的签名
     */
    public byte[] sign(byte[] data) {
        return signature.sign(data);
    }

    /**
     * 使用相同的默认用户标识验证 SM2 签名。
     *
     * @param data 非空原始数据
     * @param signed DER 编码的签名，可为空
     * @return 签名匹配时返回 true
     */
    public boolean verify(byte[] data, byte[] signed) {
        return signature.verify(data, signed);
    }
}
