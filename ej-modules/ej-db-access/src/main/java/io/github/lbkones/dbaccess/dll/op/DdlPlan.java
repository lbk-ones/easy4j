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
 * 只读结构差异预览。它描述可能需要的变更，生成预览本身不会执行 SQL。
 *
 * @param desired 由实体或表模型转换出的期望结构
 * @param actual 数据库实际结构，目标不存在时为 {@code null}
 * @param changes 按生成顺序记录的差异列表
 */
public record DdlPlan(TableStructure desired, TableStructure actual, List<Change> changes) {
    /**
     * 复制差异列表，使返回计划不受原列表后续变更影响。
     *
     * @param desired 供比较的期望表结构
     * @param actual 读取到的实际表结构，目标表不存在时为空
     * @param changes 需要复制的变更记录列表
     */
    public DdlPlan {
        changes = List.copyOf(changes);
    }

    /**
     * 将有 SQL 的变更按计划顺序拼成脚本。需人工判断且没有 SQL 的变更仍保留在 {@link #changes()} 中。
     *
     * @return 用于审阅或后续手动执行的脚本，没有可生成语句时为 {@code null}
     */
    public String toSql() {
        return DdlPlanner.script(changes.stream().flatMap(change -> change.statements().stream()).toList());
    }

    /**
     * 描述一个结构差异及其可选的 DDL 语句。
     *
     * @param kind 变更类别
     * @param objectName 受影响的表、列或索引名称
     * @param description 能够解释差异的描述
     * @param risk 应用该变更前应关注的风险等级
     * @param statements 当前方言可以生成的 SQL，无法安全生成时为空列表
     */
    public record Change(Kind kind, String objectName, String description, Risk risk, List<String> statements) {
        /**
         * 复制 SQL 列表，使差异项不受外部列表后续变更影响。
         *
         * @param kind 当前差异的类型
         * @param objectName 发生差异的对象名称
         * @param description 说明差异的文本
         * @param risk 审阅或应用该变更时要关注的风险等级
         * @param statements 需要复制的 SQL 语句列表
         */
        public Change {
            statements = List.copyOf(statements);
        }
    }

    /**
     * 区分建表、对象类型冲突、列变更、主键变更、索引变更以及表或列注释变更。
     */
    public enum Kind {
        CREATE_TABLE, OBJECT_TYPE, ADD_COLUMN, ALTER_COLUMN, DROP_COLUMN, PRIMARY_KEY,
        ADD_INDEX, ALTER_INDEX, DROP_INDEX, TABLE_COMMENT, COLUMN_COMMENT
    }

    /**
     * 描述应用差异时需要关注的影响范围，供调用方决定是否人工检查。
     */
    public enum Risk {
        /**
         * 新增对象或更新注释，既有结构无需删除。
         */
        ADDITIVE,
        /**
         * 执行前应检查已有数据或被引用的数据库约束。
         */
        REVIEW,
        /**
         * 应用变更可能删除现有数据、约束或索引。
         */
        DESTRUCTIVE
    }
}
