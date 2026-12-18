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
package io.github.lbkones.dbaccess.dll;

import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;

import java.lang.annotation.*;

@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DDLTable {

    @Desc("表名")
    String tableName() default "";

    @Desc("数据库引擎，mysql专用")
    String engine() default "";

    @Desc("字符集（支持emoji），mysql专用")
    String charset() default "";

    @Desc("排序规则，mysql专用")
    String collate() default "";

    @Desc("是否存在，只支持mysql、pg")
    boolean ifNotExists() default false;

    @Desc("pg数据库中的unlogged表")
    boolean pgUnlogged() default false;

    @Desc("pg 继承表")
    String pgInherits() default "";

    @Desc("表名注释")
    String comment() default "";

    @Desc("索引信息")
    DDLIndex[] indexes() default {};
}
