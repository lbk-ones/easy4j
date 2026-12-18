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
package io.github.lbkones.dbaccess.orm.mapper;

import java.lang.annotation.*;

/**
 * 声明原生查询，返回实体、投影对象、首列标量或对应的 List、Optional。
 * 问号按顺序绑定，命名参数使用单个 Map、
 * {@link OrmParam} 或编译时保留的 Java 参数名。
 * 与 IDBAccess 原生查询一样，调用者需要自行声明租户和逻辑删除条件。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OrmQuery {
    /**
     * 固定查询文本，不进行字符串插值。
     *
     * @return 预编译查询语句，同一命名参数可以在不同位置重复出现
     */
    String value();
}
