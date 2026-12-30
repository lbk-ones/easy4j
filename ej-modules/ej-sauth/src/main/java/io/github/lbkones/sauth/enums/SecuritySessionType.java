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
package io.github.lbkones.sauth.enums;

import io.github.lbkones.pure.text.StrUtil;

/**
 * 认证会话的内置存储类型，供配置绑定后的策略装配和建表判定共用。
 *
 * @author bokun.li
 * @date 2025-05
 */
public enum SecuritySessionType {

    DB,

    REDIS,

    JVM_MEMORY;

    /**
     * 解析存储类型，配置中的连字符与枚举名中的下划线等价，忽略大小写。
     *
     * @param name 配置值或枚举名称，可为空
     * @return 对应的存储类型，空值或不识别的名称返回空
     */
    public static SecuritySessionType get(String name) {
        if (StrUtil.isBlank(name)) return null;
        String normalized = StrUtil.trim(name).replace('-', '_');
        for (SecuritySessionType value : values()) {
            if (value.name().equalsIgnoreCase(normalized)) {
                return value;
            }
        }
        return null;
    }
}
