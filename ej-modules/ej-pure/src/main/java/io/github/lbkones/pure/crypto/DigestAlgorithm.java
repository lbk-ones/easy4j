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
 * 声明常用 JCA 摘要集合。MD5 和 SHA1 适用于已有协议及校验和兼容。
 */
public enum DigestAlgorithm {
    MD5("MD5"),
    SHA1("SHA-1"),
    SHA256("SHA-256"),
    SHA384("SHA-384"),
    SHA512("SHA-512"),
    SHA3_256("SHA3-256"),
    SHA3_512("SHA3-512"),
    SM3("SM3");

    private final String value;

    /**
     * 保存 JCA 中的算法名称。
     *
     * @param value 非空标准名称
     */
    DigestAlgorithm(String value) {
        this.value = value;
    }

    /**
     * 获取算法的 JCA 名称。
     *
     * @return 标准算法名称
     */
    public String getValue() {
        return value;
    }
}
