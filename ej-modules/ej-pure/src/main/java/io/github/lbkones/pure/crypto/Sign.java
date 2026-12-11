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

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.util.Base64;
import java.util.Objects;

/**
 * 以私钥生成数字签名，以公钥验证签名。实例可并发使用，签名器按线程复用，
 * 每次调用重新初始化对应的密钥和参数。
 */
public final class Sign {
    private static final ThreadLocal<State> LOCAL = new ThreadLocal<>();
    private static final PSSParameterSpec PSS_SHA256 =
            new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1);

    private final SignAlgorithm algorithm;
    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final Provider provider;

    /**
     * 使用指定算法和密钥对。
     *
     * @param algorithm 非空签名算法
     * @param keys 非空密钥对
     */
    public Sign(SignAlgorithm algorithm, KeyPair keys) {
        this(algorithm, keys.getPrivate(), keys.getPublic());
    }

    /**
     * 配置签名或验签所需的单端或双端密钥。
     *
     * @param algorithm 非空签名算法
     * @param privateKey 用于签名的私钥，可为空
     * @param publicKey 用于验签的公钥，可为空
     */
    public Sign(SignAlgorithm algorithm, PrivateKey privateKey, PublicKey publicKey) {
        if (privateKey == null && publicKey == null) {
            throw new IllegalArgumentException("需要至少提供一端密钥");
        }
        this.algorithm = Objects.requireNonNull(algorithm, "签名算法");
        this.privateKey = privateKey;
        this.publicKey = publicKey;
        provider = algorithm == SignAlgorithm.SM3withSM2 ? BouncyCastleSupport.provider() : null;
    }

    /**
     * 为数据生成数字签名。
     *
     * @param data 非空签名数据
     * @return 新生成的签名字节
     * @throws CryptoException 缺少私钥或签名操作失败时抛出
     */
    public byte[] sign(byte[] data) {
        Objects.requireNonNull(data, "签名输入");
        if (privateKey == null) {
            throw new CryptoException("缺少签名私钥");
        }
        Signature signature = signature();
        try {
            signature.initSign(privateKey, CryptoSupport.random());
            signature.update(data);
            return signature.sign();
        } catch (GeneralSecurityException | RuntimeException failure) {
            LOCAL.remove();
            throw new CryptoException("签名失败", failure);
        }
    }

    /**
     * 按 UTF-8 编码文本并生成 Base64 签名。
     *
     * @param data 非空文本
     * @return Base64 签名
     */
    public String signBase64(String data) {
        return Base64.getEncoder().encodeToString(sign(data.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * 使用配置的公钥核对签名和数据。
     *
     * @param data 非空原始数据
     * @param signed 待验证的签名字节，可为空
     * @return 签名匹配时返回 true，编码无效或不匹配时返回 false
     * @throws CryptoException 缺少公钥或无法初始化验签时抛出
     */
    public boolean verify(byte[] data, byte[] signed) {
        Objects.requireNonNull(data, "验签输入");
        if (signed == null || signed.length == 0) {
            return false;
        }
        if (publicKey == null) {
            throw new CryptoException("缺少验签公钥");
        }
        Signature signature = signature();
        try {
            signature.initVerify(publicKey);
            signature.update(data);
            return signature.verify(signed);
        } catch (SignatureException invalid) {
            LOCAL.remove();
            return false;
        } catch (GeneralSecurityException | RuntimeException failure) {
            LOCAL.remove();
            throw new CryptoException("验签失败", failure);
        }
    }

    /**
     * 查找或构造当前线程的签名器。PSS 的参数在该签名器首次创建时明确设置。
     *
     * @return 对应算法和 Provider 的签名器
     */
    private Signature signature() {
        State state = LOCAL.get();
        if (state == null || state.algorithm() != algorithm || state.provider() != provider) {
            try {
                Signature signature = provider == null ? Signature.getInstance(algorithm.getValue())
                        : Signature.getInstance(algorithm.getValue(), provider);
                AlgorithmParameterSpec parameters = algorithm == SignAlgorithm.RSASSA_PSS_SHA256 ? PSS_SHA256 : null;
                if (parameters != null) {
                    signature.setParameter(parameters);
                }
                state = new State(algorithm, provider, signature);
                LOCAL.set(state);
            } catch (GeneralSecurityException failure) {
                throw new CryptoException("无法初始化签名算法 " + algorithm.getValue(), failure);
            }
        }
        return state.signature();
    }

    /**
     * 保存当前线程最后使用的签名器。
     *
     * @param algorithm 签名算法
     * @param provider Provider，空值表示默认
     * @param signature 对应的签名器
     */
    private record State(SignAlgorithm algorithm, Provider provider, Signature signature) {
    }
}
