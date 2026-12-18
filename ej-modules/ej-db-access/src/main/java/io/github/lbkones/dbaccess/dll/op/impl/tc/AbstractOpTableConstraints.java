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
package io.github.lbkones.dbaccess.dll.op.impl.tc;

import io.github.lbkones.dbaccess.jdbc.DDL;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.op.DdlKeys;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.api.OpTableConstraints;
import lombok.Getter;

import java.util.List;

/**
 * 根据表模型生成表级主键、唯一键、检查约束和自定义约束。
 *
 * @author bokun.li
 */
@Getter
public abstract class AbstractOpTableConstraints implements OpTableConstraints {

    private OpContext opContext;

    /**
     * 判断是否已经在列声明中生成主键，防止表级约束再次声明相同主键。
     *
     * @param fields 当前表的非空字段列表
     * @return 默认由表约束生成主键，要求内联的方言可覆盖此方法
     */
    protected boolean hasInlinePrimaryKey(List<DDLFieldInfo> fields) {
        return false;
    }

    /**
     * 设置生成约束所需的表模型及方言。
     *
     * @param opContext 提供表定义、方言和连接的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 提取当前表模型的表级约束，按主键、唯一键及字段检查约束的顺序生成。
     *
     * @return 可拼接到建表语句中的约束片段列表
     */
    @Override
    public List<String> getTableConstraints() {
        CheckUtils.checkByLambda(opContext, OpContext::getDdlTableInfo);
        List<String> segments = ListTs.newList();
        handlerConstraint(opContext.getDdlTableInfo(), opContext.getOpConfig(), segments);
        return segments;
    }

    /**
     * 合并所有主键列生成一条主键约束，再按模型分组生成单列或联合唯一键，最后生成检查和自定义约束。
     *
     * @param ddlTableInfo 包含字段和键定义的表模型
     * @param opConfig 用于清理名称、限制长度和转义字段名的操作配置
     * @param segments 收集表级约束 SQL 的列表
     */
    private void handlerConstraint(DDLTableInfo ddlTableInfo, OpConfig opConfig, List<String> segments) {
        List<DDLFieldInfo> fields = ddlTableInfo.getFieldInfoList();
        if (ListTs.isEmpty(fields)) return;
        String tableName = opConfig.replaceSpecialSymbol(ddlTableInfo.getTableName());
        List<String> primary = DdlKeys.primary(fields);
        if (!primary.isEmpty() && !hasInlinePrimaryKey(fields)) {
            addKey(segments, "pk_" + tableName, "PRIMARY KEY", primary, opConfig);
        }
        int index = 0;
        for (List<String> unique : DdlKeys.unique(fields, opContext.getDbType())) {
            addKey(segments, "uk_" + tableName + "_" + index++, "UNIQUE", unique, opConfig);
        }
        for (DDLFieldInfo field : fields) {
            if (StrUtil.isNotBlank(field.getCheck())) {
                String name = opConfig.get63UnderLineName("check_" + tableName + "_" + index++);
                segments.add(DDL.constraint(name, "CHECK (" + field.getCheck() + ")", null));
            }
            if (field.getConstraint() != null) {
                for (String constraint : field.getConstraint()) {
                    String name = opConfig.get63UnderLineName("ctk_" + tableName + "_" + index++);
                    segments.add(DDL.constraint(name, constraint, null));
                }
            }
        }
    }

    /**
     * 给列名应用方言转义，并将同一个键的列按声明顺序合并为一条约束。
     *
     * @param segments 用于接收新约束的 SQL 片段列表
     * @param name 生成的键约束名称
     * @param type 主键或唯一键约束类型
     * @param fields 属于该约束的有序列名列表
     * @param config 提供名称长度及列名转义规则的操作配置
     */
    private void addKey(List<String> segments, String name, String type, List<String> fields, OpConfig config) {
        List<String> columns = fields.stream()
                .map(field -> config.getColumnNameAndEscape(field, opContext.getConnection(), false)).toList();
        segments.add(DDL.constraint(config.get63UnderLineName(name), type, columns));
    }
    /**
     * 提供由方言实现补充表级配置的扩展点。
     *
     * @return 通用实现没有额外配置，返回 {@code null}
     */
    @Override
    public List<String> getTableOptions() {
        return null;
    }

    /**
     * 提供由方言实现补充表分区配置的扩展点。
     *
     * @return 通用实现没有分区配置，返回 {@code null}
     */
    @Override
    public List<String> getPartitionOptions() {
        return null;
    }
}
