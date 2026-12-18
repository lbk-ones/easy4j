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

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.dbaccess.jdbc.BoundSql;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.runner.SqlReplacer;
import io.github.lbkones.dbaccess.orm.sql.InsertSql;
import io.github.lbkones.dbaccess.orm.sql.dialect.JdbcBatchInsertSql;
import io.github.lbkones.dbaccess.orm.sql.dialect.OracleBatchInsertSql;
import io.github.lbkones.pure.collection.MapUtil;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 只使用语句模板和内存中的字段校验构造、占位符和方言布局，不初始化数据源。
 */
class OrmSqlBuilderTest {

    /**
     * 混合连接类型按调用顺序渲染，分页不改写源查询或重新排列绑定参数。
     */
    @Test
    void buildsClausesInSqlOrderWithoutMutatingTheQuery() {
        SQL query = new SQL().SELECT_DISTINCT("a.id", "b.label")
                .FROM("a")
                .LEFT_OUTER_JOIN("b on a.id = b.id")
                .JOIN("c on b.id = c.id")
                .ORDER_BY("a.id")
                .WHERE("a.label = :name or b.label = :name")
                .applyIf(true, sql -> sql.WHERE("c.active = :active"))
                .GROUP_BY("a.id", "b.label")
                .HAVING("count(*) > 1");
        String expected = "select distinct a.id, b.label from a left outer join b on a.id = b.id"
                + " join c on b.id = c.id where (a.label = :name or b.label = :name) and (c.active = :active)"
                + " group by a.id, b.label having count(*) > 1 order by a.id";
        assertEquals(expected + " limit 10,10", query.page(PageDialect.of(DbType.MYSQL), new Page<>(2, 10)));
        assertEquals(expected, query.toString());
        assertEquals(List.of("A", "A", true), BoundSql.bind(expected, Map.of("name", "A", "active", true)).args());
        assertEquals("delete from t where (a = ?) or (b = ?)",
                new SQL().DELETE_FROM("t").WHERE("a = ?").OR().WHERE("b = ?").toString());
        assertEquals("update t set a = ?, b = ? where id = ?",
                new SQL().UPDATE("t").SET("a = ?", "b = ?").WHERE("id = ?").toString());
        assertThrows(IllegalStateException.class, () -> new SQL().UPDATE("t").toString());
        assertThrows(IllegalArgumentException.class, () -> new SQL().SELECT("a").FROM("t").JOIN(" "));
    }

    /**
     * 文本、注释和 PostgreSQL 转换操作符中的字符不产生绑定，日志也不能替换字面问号。
     */
    @Test
    void protectsLiteralsAndCommentsAndRetainsExplicitNull() {
        String prefix = "select ':skip ? ''x', \"col:skip\", $$:skip$$, $tag$:skip$tag$, "
                + "/* :skip ? */ -- :skip ?\n";
        Map<String, Object> values = MapUtil.newHashMap();
        values.put("value", null);
        values.put("ids", List.of(3, 5));
        var bound = BoundSql.bind(prefix + ":value::int where id in (:ids) or x = :value", values);
        assertEquals(prefix + "?::int where id in (?, ?) or x = ?", bound.sql());
        assertEquals(Arrays.asList(null, 3, 5, null), bound.args());
        assertEquals(prefix + "NULL::int where id in (3, 5) or x = NULL",
                SqlReplacer.replacePlaceholders(bound.sql(), bound.args(), null));
        assertEquals("select * from t -- end\n where id = :id -- ok\n order by id",
                SQL.of("select * from t -- end").WHERE("id = :id -- ok").ORDER_BY("id").toString());
        byte[] bytes = {1, 2};
        assertSame(bytes, BoundSql.bind("select :data", Map.of("data", bytes)).args().get(0));
    }

    /**
     * 拒绝混合参数及未提供的键。只有问号时仍将 Map 当作一个普通 JDBC 实参。
     */
    @Test
    void rejectsInvalidBindingsAndKeepsPositionalArguments() {
        Map<String, Integer> args = Map.of("a", 1);
        assertThrows(AccessException.class, () -> BoundSql.bind("select :a, ?", args));
        assertThrows(AccessException.class, () -> BoundSql.bind("select :a", 1));
        assertThrows(AccessException.class, () -> BoundSql.bind("select :b", args));
        assertThrows(AccessException.class, () -> BoundSql.bind("select :ids", Map.of("ids", new int[0])));
        assertSame(args, BoundSql.bind("select ?::json", args).args().get(0));
    }

    /**
     * 多行插入的行序、列序和参数顺序必须一致。SQL Server 保留生成键输出，
     * Oracle 联合写入只跳过 SQL 字面量 null 的绑定。
     */
    @Test
    void alignsValuesOutputAndOracleBindings() {
        var first = field(1, "a", 1);
        var last = field(2, "b", null);
        var context = new RuntimeContext<>()
                .setDbType(DbType.SQL_SERVER.getDb())
                .setTableName("t")
                .setOperateType(OperateType.INSERT)
                .setAutoIncrementList(List.of(field(1, "id", null)))
                .setInsertFields(List.of(last, field(2, "a", 3), field(1, "b", 2), first));
        assertEquals("insert into t (a, b) output inserted.id values (?, ?), (?, ?)",
                new InsertSql().build(context));
        assertEquals(Arrays.asList(1, 2, 3, null), context.getArgs());
        assertEquals("insert into t (a, b) values (?, ?)", new JdbcBatchInsertSql().build(context));
        assertEquals("insert into t (a, b) (select ? as a, ? as b from dual union all "
                + "select ? as a, null as b from dual)", new OracleBatchInsertSql().build(context));
        assertEquals(List.of(1, 2, 3), context.getArgs());
        last.setColumnName("different");
        assertThrows(AccessException.class, () -> new JdbcBatchInsertSql().build(context));
    }

    /**
     * 构造指定行中的普通占位列。
     *
     * @param group 行号
     * @param name 不需要定界的列名
     * @param value 本行的绑定值，可以为空
     * @return 仅供当前场景使用的字段
     */
    private AccessField field(int group, String name, Integer value) {
        var field = new AccessField();
        field.setGroup(group);
        field.setColumnName(name);
        field.setEscapeColumnName(name);
        field.setColumnValue(value);
        return field;
    }
}
