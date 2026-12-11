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
 * 定义常用数字签名算法。RSASSA_PSS_SHA256 使用 SHA-256 摘要及 32 字节盐，
 * SM3withSM2 由可选 BC 实现。
 */
public enum SignAlgorithm {
    SHA256withRSA("SHA256withRSA"),
    SHA512withRSA("SHA512withRSA"),
    RSASSA_PSS_SHA256("RSASSA-PSS"),
    SHA256withECDSA("SHA256withECDSA"),
    SHA384withECDSA("SHA384withECDSA"),
    Ed25519("Ed25519"),
    SM3withSM2("SM3withSM2");

    private final String value;

    /**
     * 记录算法的 JCA 标准名称。
     *
     * @param value 非空算法名称
     */
    SignAlgorithm(String value) {
        this.value = value;
    }

    /**
     * 取得标准 JCA 签名名称。
     *
     * @return 算法名称
     */
    public String getValue() {
        return value;
    }
}
