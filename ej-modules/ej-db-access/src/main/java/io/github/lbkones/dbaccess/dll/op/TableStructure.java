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
package io.github.lbkones.dbaccess.dll.op;

import java.util.List;

/**
 * 统一表示模型中的期望表结构和 JDBC 读取的实际表结构，供差异比较和调用方读取。
 *
 * @param identity 目录、模式及对象名称
 * @param objectType 对象类型，例如表或视图
 * @param comment 表注释原文
 * @param columns 按定义顺序排列的列
 * @param primaryKey 按键顺序排列的主键列名
 * @param indexes 普通索引和唯一索引的定义列表
 */
public record TableStructure(TableIdentity identity, String objectType, String comment, List<Column> columns,
                             List<String> primaryKey, List<Index> indexes) {
    /**
     * 复制列、主键和索引列表，防止调用方后续变更原列表影响结构快照。
     *
     * @param identity 用于确定表所属目录、模式和名称的标识
     * @param objectType JDBC 对象类型或期望对象类型
     * @param comment 表注释原文
     * @param columns 需要复制的列列表
     * @param primaryKey 需要复制的有序主键列列表
     * @param indexes 需要复制的索引列表
     */
    public TableStructure {
        columns = List.copyOf(columns);
        primaryKey = List.copyOf(primaryKey);
        indexes = List.copyOf(indexes);
    }

    /**
     * 供差异比较的列定义，保留驱动无法识别的属性状态。
     *
     * @param name 列名
     * @param type 规范化后的数据库类型描述
     * @param nullable 列是否允许为空，驱动未知时为 {@code null}
     * @param defaultExpression 规范化后的默认值表达式，无默认值时为空
     * @param comment 列注释原文
     * @param autoIncrement 是否为自动递增列
     */
    public record Column(String name, String type, Boolean nullable, String defaultExpression, String comment,
                         boolean autoIncrement) {
    }

    /**
     * 统一的索引定义。JDBC 驱动可能将唯一约束表示为唯一索引，也可能省略表达式、排序方向或筛选条件。
     *
     * @param name 索引名
     * @param unique 索引是否具有唯一性约束
     * @param keys 按索引键次序排列的字段或表达式
     * @param predicate 索引的筛选条件，缺少条件或驱动未提供时为空
     */
    public record Index(String name, boolean unique, List<Key> keys, String predicate) {
        /**
         * 复制索引键列表，使索引快照保留定义时的列顺序。
         *
         * @param name 索引名
         * @param unique 索引是否要求键值唯一
         * @param keys 按定义顺序提供的索引键列表
         * @param predicate 索引筛选条件，没有条件或驱动未提供时为空
         */
        public Index {
            keys = List.copyOf(keys);
        }

        /**
         * 索引定义中的一个有序键。
         *
         * @param expression 列名或驱动提供的表达式，驱动未提供时可以为空
         * @param descending 是否降序，驱动未提供方向时为 {@code null}
         */
        public record Key(String expression, Boolean descending) {
        }
    }
}
