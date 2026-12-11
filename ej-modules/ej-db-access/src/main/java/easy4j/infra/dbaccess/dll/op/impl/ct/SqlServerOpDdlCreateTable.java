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
package easy4j.infra.dbaccess.dll.op.impl.ct;

import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.enums.DbType;
import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.DDLTableInfo;
import easy4j.infra.dbaccess.dll.op.OpContext;

import java.util.List;

/**
 * 为 SQL Server 生成表及列的扩展属性。注释和值使用 Unicode 字符串字面量。
 *
 * @author bokun.li
 */
public class SqlServerOpDdlCreateTable extends AbstractOpDdlCreateTable {

    /**
     * 判断是否应对当前数据库使用 SQL Server 的建表和注释规则。
     *
     * @param opContext 提供数据库类型的操作上下文
     * @return 当前数据库为 SQL Server 时返回 {@code true}
     */
    @Override
    public boolean match(OpContext opContext) {
        return DbType.SQL_SERVER.getDb().equals(opContext.getDbType());
    }

    /**
     * 依次收集表注释和实际有内容的列注释。只有列注释时仍会生成列对应的扩展属性。
     *
     * @return 需要在建表后执行的注释 SQL 列表
     */
    @Override
    public List<String> getCreateTableComments() {
        List<String> commentsList = ListTs.newList();
        String tableComment = getTableComment();
        if (StrUtil.isNotBlank(tableComment)) commentsList.add(tableComment);
        List<DDLFieldInfo> fieldInfoList = getOpContext().getDdlTableInfo().getFieldInfoList();
        for (DDLFieldInfo ddlFieldInfo : fieldInfoList) {
            String fieldComment = this.getFieldComment(ddlFieldInfo);
            if (StrUtil.isNotBlank(fieldComment)) {
                commentsList.add(fieldComment);
            }
        }
        return commentsList;
    }

    /**
     * 使用表模式和表名生成表级说明扩展属性。
     *
     * @return 表注释语句，未设置注释时为空字符串
     */
    @Override
    public String getTableComment() {
        String comment = getTableComments();
        DDLTableInfo table = getOpContext().getDdlTableInfo();
        return StrUtil.isBlank(comment) ? "" : extendedProperty(comment, table.getSchema(), table.getTableName());
    }

    /**
     * 使用模式、表名和转义后的列名生成列级说明扩展属性。
     *
     * @param ddlFieldInfo 提供字段注释及相关标识符的定义
     * @return 列注释语句，未设置注释时为空字符串
     */
    @Override
    public String getFieldComment(DDLFieldInfo ddlFieldInfo) {
        String comment = getFieldComments(ddlFieldInfo);
        if (StrUtil.isBlank(comment)) return "";
        OpContext context = getOpContext();
        String name = context.getOpConfig().getColumnNameAndEscape(ddlFieldInfo.getName(), context.getDialect(), false);
        String schema = StrUtil.blankToDefault(ddlFieldInfo.getSchema(), context.getSchema());
        String tableName = StrUtil.blankToDefault(ddlFieldInfo.getTableName(), context.getTableName());
        return extendedProperty(comment, schema, tableName) + ",\n@level2type = N'COLUMN',\n@level2name = " + literal(name);
    }

    /**
     * 构造增加说明扩展属性的公共片段，包括模式和表两级定位参数。
     *
     * @param comment 表或列注释原文
     * @param schema 对象所在模式，空白时采用默认模式名
     * @param tableName 扩展属性所属的表名
     * @return 可用于添加表注释或继续拼接列定位的扩展属性语句
     */
    private String extendedProperty(String comment, String schema, String tableName) {
        return "EXEC sp_addextendedproperty \n" +
                "@name = N'MS_Description',\n" +
                "@value = N" + getOpContext().getOpConfig().wrapSingleQuote(comment) + ",\n" +
                "@level0type = N'SCHEMA',\n" +
                "@level0name = " + literal(StrUtil.blankToDefault(schema, "dbo")) + ",\n" +
                "@level1type = N'TABLE',\n" +
                "@level1name = " + literal(tableName);
    }

    /**
     * 去除 SQL 标识符引用符，再将名称写成 Unicode 字符串字面量。
     *
     * @param name 模式、表或字段标识符
     * @return 已转义的 Unicode 字面量
     */
    private String literal(String name) {
        return "N" + getOpContext().getOpConfig().wrapSingleQuote(getOpContext().getDialect().unescape(name));
    }
}
