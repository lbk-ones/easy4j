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
package io.github.lbkones.mybatisplus;

import io.github.lbkones.base.properties.MybatisProperties;
import org.springframework.beans.BeanUtils;

/**
 * 保留 MyBatis-Plus 的应用注入类型，实际配置由基础模块绑定。
 */
public class MybatisPlusProperties extends MybatisProperties {
    /**
     * 使用基础模块的默认 MyBatis 属性。
     */
    public MybatisPlusProperties() {
    }

    /**
     * 创建供模块使用的配置快照。
     *
     * @param properties 统一绑定的 MyBatis 属性
     */
    public MybatisPlusProperties(MybatisProperties properties) {
        BeanUtils.copyProperties(properties, this);
    }
}
