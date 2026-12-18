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
package io.github.lbkones.registry;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Locale;

/**
 * 注册中心后端类型。直连场景使用 NONE，避免创建订阅和后端连接。
 */
public enum RegisterType {
    JDBC,
    NACOS,
    NONE;

    /**
     * 兼容原配置的大小写及分隔符宽松匹配规则。
     *
     * @param value 后端类型名称，允许为空
     * @return 匹配到的后端，空值返回 null
     * @throws IllegalArgumentException 后端名称不受支持
     */
    public static RegisterType parse(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        return valueOf(value.replaceAll(SysConstant.CONFIG_ENUM_SEPARATOR_REGEX, SP.EMPTY).toUpperCase(Locale.ROOT));
    }
}
