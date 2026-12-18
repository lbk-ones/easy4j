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
package io.github.lbkones.encryption.config;

import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.ApiEncryptionProperties;
import org.springframework.beans.BeanUtils;

import java.util.stream.Stream;

/**
 * 加密模块的运行时视图，补充框架内部接口的排除规则。
 */
public class EncryptionProperties extends ApiEncryptionProperties {
    /**
     * 使用统一的默认加密配置。
     */
    public EncryptionProperties() {
    }

    /**
     * 从当前应用的统一模型提取加密模块的配置。
     *
     * @param properties 统一绑定的 API 加密配置
     */
    public EncryptionProperties(ApiEncryptionProperties properties) {
        BeanUtils.copyProperties(properties, this);
    }

    /**
     * 合并框架内建排除项与应用配置的排除包。
     *
     * @return 逗号分隔的包名前缀
     */
    @Override
    public String getSkipList() {
        return String.join(SP.COMMA, Stream.of(
                "com.alibaba.druid",
                "com.github.xiaoymin.knife4j",
                "easy4j.",
                "io.github.lbkones.",
                "org.springdoc.",
                "de.codecentric.boot.admin.",
                "org.springframework.boot.actuate",
                super.getSkipList()
        ).filter(StrUtil::isNotBlank).toList());
    }
}
