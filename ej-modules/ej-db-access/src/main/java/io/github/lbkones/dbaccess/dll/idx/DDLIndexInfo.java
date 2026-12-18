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
package io.github.lbkones.dbaccess.dll.idx;

import io.github.lbkones.pure.core.Desc;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class DDLIndexInfo {

    /**
     * schema
     */
    private String schema;
    /**
     * 表名
     */
    private String tableName;
    /**
     * 索引的名称，可以不填，不填会按默认规则生成
     */
    private String name;
    /**
     * 索引类型名称
     */
    private String indexTypeName;
    /**
     * 索引名称前缀
     */
    private String indexNamePrefix;
    /**
     * 部分数据库索引支持 USING [索引类型]  PostgreSQL、部分MySql、
     */
    @Desc("部分数据库索引支持 USING [索引类型]  PostgreSQL、部分MySql")
    private String using;
    /**
     * 索引的键
     * 如果是特殊的键比如千缀索引 就写成这样`name`(20)
     */
    @Desc("必填")
    private String[] keys;
    /**
     * 索引的类型
     */
    private IndexType type;

    /**
     * 特殊索引解析的时候进行参数传参
     */
    private String[] args;

    /**
     * 注解信息
     */
    private DDLIndex ddlIndex;
}
