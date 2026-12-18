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

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.op.impl.idx.CommonOpDdlIndexImpl;
import io.github.lbkones.dbaccess.jdbc.DDL;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 从方言操作和原有模板入口校验 DDL 片段的顺序、转义和扩展隔离。
 * 各用例使用独立的模拟方言上下文，不发出数据库请求。
 */
class DdlSqlTest {

    /**
     * 只清理模板的空格和缺省参数，填入的字面量即使再次出现模板标记也应保持原文。
     * 额外参数允许覆盖只读模型，不应清除 SQL Server 的方括号标识符。
     */
    @Test
    void preservesLiteralsAndReadOnlyTemplateParameters() {
        var config = new OpConfig();
        var fields = Map.of("DEFAULT", "DEFAULT", "OPTIONAL", "OPTIONAL");
        var model = Map.of("DEFAULT", "default 0");
        String literal = "default '[OPTIONAL]  $1\\x'";
        String sql = config.patchStrWithTemplate(model,
                "  [external]  [OPTIONAL]   [DEFAULT]\n[DEFAULT]   ",
                fields, Map.of("DEFAULT", literal), values -> values);
        assertEquals("[external] " + literal + "\n" + literal, sql);
        assertEquals("default 0", model.get("DEFAULT"));
        assertEquals("ENUM('a{1}','b')", DDL.type("ENUM({0})", "'a{1}','b'", null));
    }

    /**
     * 专用索引模板的扩展名也可能是另一实例的 SQL 标识符。
     * 在第一个实例中登记扩展后，第二个实例仍需原样输出这个名称。
     */
    @Test
    void keepsDialectExtensionsLocal() {
        var context = DdlTestContexts.forDialect(DbType.MYSQL, "MySQL");
        var index = new DDLIndexInfo().setTableName("orders").setKeys(new String[]{"item_id"});
        var first = new ExtendedIndex();
        first.setOpContext(context);
        first.put("custom_item", "using_custom_clause");
        assertTrue(first.getIndexes(index).endsWith("using_custom_clause"));
        var second = new ExtendedIndex();
        second.setOpContext(context);
        assertTrue(second.getIndexes(index).endsWith("[custom_item]"));
    }

    /**
     * 自定义方言在公共索引模板上附加自己的片段，便于检查实例间隔离。
     */
    private static final class ExtendedIndex extends CommonOpDdlIndexImpl {

        /**
         * 在索引语法末尾保留一个未预先登记的方括号名称。
         *
         * @return 需要按实例参数判断是否替换的索引模板
         */
        @Override
        public String getTemplate() {
            return super.getTemplate() + " [custom_item]";
        }
    }

    /**
     * 声明自定义步长时 Oracle 和 PostgreSQL 使用成对选项，Db2 可以只声明一项。
     * 计算列中的字符串间隔和可选存储方式也应保留。
     */
    @Test
    void rendersIdentityAndGeneratedColumns() {
        assertEquals("GENERATED ALWAYS AS IDENTITY", DDL.identity(0, 1, false));
        assertEquals("GENERATED ALWAYS AS IDENTITY(START WITH 3 INCREMENT BY 1)", DDL.identity(3, 0, false));
        assertEquals("GENERATED ALWAYS AS IDENTITY (INCREMENT BY 2)", DDL.identity(0, 2, true));
        assertEquals("GENERATED ALWAYS AS IDENTITY (START WITH 3, INCREMENT BY 2)", DDL.identity(3, 2, true));
        var field = new DDLFieldInfo().setFieldClass(String.class)
                .setGeneratedAlwaysAs("label || '  x'").setGeneratedAlwaysAsNotNull(true);
        var context = DdlTestContexts.forDialect(DbType.POSTGRE_SQL, "PostgreSQL");
        assertEquals("generated always as (label || '  x') stored not null",
                OpSelector.selectOpCC(context).getColumnConstraints(field));
    }

    /**
     * MySQL 改名需要重复类型定义。列名已经被转换为下划线形式时不得再拼接一次旧列名。
     */
    @Test
    void renamesColumnWithoutRepeatingTheOldIdentifier() {
        var field = new DDLFieldInfo().setName("itemLabel").setFieldClass(String.class).setDataLength(20);
        var table = new DDLTableInfo().setTableName("orders").setFieldInfoList(List.of(field));
        var context = DdlTestContexts.forDialect(DbType.MYSQL, "MySQL")
                .setTableName(table.getTableName()).setDdlTableInfo(table);
        String sql = OpSelector.selectOpDdlAlter(context).renameColumnName("itemLabel", "newLabel");
        String oldName = context.getOpConfig().getColumnNameAndEscape("itemLabel", context.getDialect(), false);
        String newName = context.getOpConfig().getColumnNameAndEscape("newLabel", context.getDialect(), false);
        assertTrue(sql.endsWith("change column " + oldName + " " + newName + " VARCHAR(20)"), sql);
    }

    /**
     * 由 SQL Server 的建表实现渲染扩展属性，验证表级和列级定位、默认模式及原文引号转义。
     */
    @Test
    void rendersSqlServerDescriptionsWithoutRebindingTemplateText() {
        var field = new DDLFieldInfo().setName("itemLabel").setComment("it's  [TABLE]");
        var table = new DDLTableInfo().setTableName("orders").setComment("orders  [COLUMN]")
                .setFieldInfoList(List.of(field));
        var context = DdlTestContexts.forDialect(DbType.SQL_SERVER, "Microsoft SQL Server")
                .setTableName(table.getTableName()).setDdlTableInfo(table);
        var comments = OpSelector.selectOpCreateTable(context).getCreateTableComments();
        assertEquals(2, comments.size());
        assertTrue(comments.get(0).contains("@value = N'orders  [COLUMN]'"));
        assertTrue(comments.get(0).contains("@level0name = N'dbo'"));
        assertTrue(comments.get(0).endsWith("@level1name = N'orders'"));
        assertTrue(comments.get(1).contains("@value = N'it''s  [TABLE]'"));
        assertTrue(comments.get(1).endsWith("@level2name = N'item_label'"));
    }

    /**
     * 用有序列和表级约束生成脚本，空行不生成语句，已有分号不重复添加。
     */
    @Test
    void preservesDefinitionOrderAndStatementBoundaries() {
        String key = DDL.constraint("pk_items", "PRIMARY KEY", List.of("id", "sku"));
        String body = DDL.definitions(List.of("id int", "sku int"), List.of(key));
        assertEquals(" id int,\n sku int,\n CONSTRAINT pk_items PRIMARY KEY (id, sku)", body);
        assertEquals("create table items(\n" + body + "\n);\nCOMMENT ON TABLE items IS 'x';",
                DdlPlanner.script(List.of("create table items(\n" + body + "\n);", "  ",
                        DDL.comment("items", null, "'x'"))));
        assertNull(DdlPlanner.script(List.of("")));
    }
}
