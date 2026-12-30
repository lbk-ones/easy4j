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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.base.properties.OrmProperties;
import org.springframework.beans.BeanUtils;

/**
 * 保留数据库访问模块原有的 ORM 配置类型，字段统一由基础模块定义。
 */
public class SpringOrmProperties extends OrmProperties {
    public static final String ORM_PREFIX = OrmProperties.PREFIX;

    /**
     * 创建没有全局覆盖项的 ORM 配置。
     */
    public SpringOrmProperties() {
    }

    /**
     * 将统一配置交给原有数据库访问接口。
     *
     * @param properties 基础模块绑定的覆盖项，可为空
     */
    public SpringOrmProperties(OrmProperties properties) {
        if (properties != null) {
            BeanUtils.copyProperties(properties, this);
        }
    }
}
