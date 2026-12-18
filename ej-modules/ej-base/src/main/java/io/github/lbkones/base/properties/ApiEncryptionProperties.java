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
package io.github.lbkones.base.properties;

import lombok.Getter;
import lombok.Setter;

/**
 * API 加解密的算法、密钥和接口筛选设置。
 */
@Getter
@Setter
public class ApiEncryptionProperties {
    public static final String PREFIX = "easy4j.encryption";


    /**
     * 如果为false 则关闭接口返参入参加解密
     */
    private boolean enabled = false;

    /**
     * 是否禁用接口加解密，true代表不需要接口加解密，false代表需要接口加解密，默认为true
     */
    private boolean disabledApiEnc = true;

    /**
     * RSA私钥（用于解密请求和加密响应）
     */
    private String privateKey;

    /**
     * RSA公钥（用于解密请求和加密响应）
     */
    private String publicKey;

    /**
     * 加密方式，默认为 rsa-private
     */
    private String encryptionType = "rsa-private";


    /**
     * RSA-1024 P1填充 128
     * RSA-2048 P1填充 256
     * rsa算法分段加解密的块大小
     */
    private Integer rsaBlockSize = 256;

    /**
     * 不需要加解密的接口所在类包名的前缀,多个用逗号分隔
     */
    private String skipList;
}
