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

import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.util.Objects;

/**
 * 支持 RSA 公钥加密和私钥解密。默认使用 SHA-256 OAEP 和 SHA-256 MGF1，
 * 适用于短消息或用于封装对称密钥。输入须满足单个 RSA 块的长度约束。
 */
public final class RSA extends AsymmetricCipher {
    private static final OAEPParameterSpec OAEP_SHA256 = new OAEPParameterSpec(
            "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);

    /**
     * 生成 2048 位密钥对并使用默认 OAEP 参数。
     */
    public RSA() {
        this(KeyUtil.generateKeyPair("RSA"));
    }

    /**
     * 使用调用方提供的 RSA 密钥对。
     *
     * @param keys 非空 RSA 密钥对
     */
    public RSA(KeyPair keys) {
        this(keys.getPrivate(), keys.getPublic());
    }

    /**
     * 使用默认的 SHA-256 OAEP 参数和调用方提供的单端或双端密钥。
     *
     * @param privateKey 用于解密的 RSA 私钥，可为空
     * @param publicKey 用于加密的 RSA 公钥，可为空
     */
    public RSA(PrivateKey privateKey, PublicKey publicKey) {
        this(privateKey, publicKey, OAEP_SHA256);
    }

    /**
     * 按已有协议显式指定 OAEP 的摘要、MGF 和标签。
     *
     * @param privateKey 用于解密的 RSA 私钥，可为空
     * @param publicKey 用于加密的 RSA 公钥，可为空
     * @param parameters 非空 OAEP 参数
     */
    public RSA(PrivateKey privateKey, PublicKey publicKey, OAEPParameterSpec parameters) {
        super("RSA/ECB/OAEPPadding", null, Objects.requireNonNull(parameters, "OAEP 参数"), privateKey, publicKey);
    }

    /**
     * 与使用 RSAES-PKCS1-v1_5 的已有端点互操作。
     *
     * @param privateKey 用于解密的 RSA 私钥，可为空
     * @param publicKey 用于加密的 RSA 公钥，可为空
     * @return 使用 PKCS#1 v1.5 的实例
     */
    public static RSA pkcs1(PrivateKey privateKey, PublicKey publicKey) {
        return new RSA(privateKey, publicKey, "RSA/ECB/PKCS1Padding");
    }

    /**
     * 构造显式指定的旧协议实例。
     *
     * @param privateKey 用于解密的 RSA 私钥，可为空
     * @param publicKey 用于加密的 RSA 公钥，可为空
     * @param transformation JCA 密码转换
     */
    private RSA(PrivateKey privateKey, PublicKey publicKey, String transformation) {
        super(transformation, null, null, privateKey, publicKey);
    }
}
