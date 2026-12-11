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
 * 表示 JCA 算法初始化、密钥读取或密码运算失败，保留底层异常作为原因。
 */
public final class CryptoException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * 创建带底层原因的密码学异常。
     *
     * @param message 错误说明
     * @param cause 底层异常，可为空
     */
    public CryptoException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * 创建没有底层原因的密码学异常。
     *
     * @param message 错误说明
     */
    public CryptoException(String message) {
        super(message);
    }
}
