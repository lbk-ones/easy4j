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

import java.security.PrivateKey;
import java.security.PublicKey;

/**
 * 提供依赖可选 BC Provider 的国密入口。
 */
public final class SmUtil {
    /**
     * 通过静态方法使用国密工具。
     */
    private SmUtil() {
    }

    /**
     * 延迟初始化 SM3 摘要工具，避免加载其他国密算法时提前创建摘要器。
     */
    private static final class Sm3Holder {
        private static final Digester SM3 = new Digester(DigestAlgorithm.SM3);
    }

    /**
     * 生成新的 SM2 密钥对。
     *
     * @return 包含公钥和私钥的 SM2 工具
     */
    public static SM2 sm2() {
        return new SM2();
    }

    /**
     * 使用已有 SM2 密钥创建工具。
     *
     * @param privateKey SM2 私钥，可为空
     * @param publicKey SM2 公钥，可为空
     * @return 可执行公钥加密或私钥解密的工具
     */
    public static SM2 sm2(PrivateKey privateKey, PublicKey publicKey) {
        return new SM2(privateKey, publicKey);
    }

    /**
     * 取得 BC 的 SM3 摘要工具。
     *
     * @return 可并发复用的 SM3 摘要工具
     */
    public static Digester sm3() {
        BouncyCastleSupport.provider();
        return Sm3Holder.SM3;
    }

    /**
     * 计算 UTF-8 文本的 SM3 摘要。
     *
     * @param text 非空原始文本
     * @return 小写十六进制摘要
     */
    public static String sm3(String text) {
        return sm3().digestHex(text);
    }

    /**
     * 生成 128 位随机密钥并构造 SM4-GCM 工具。
     *
     * @return 包含新密钥的 SM4-GCM 工具
     */
    public static SM4 sm4() {
        return sm4(KeyUtil.generateKey("SM4").getEncoded());
    }

    /**
     * 创建使用固定 SM4 密钥的认证加密工具。
     *
     * @param key 非空 16 字节密钥
     * @return 可并发复用的 SM4-GCM 工具
     */
    public static SM4 sm4(byte[] key) {
        return new SM4(key);
    }
}
