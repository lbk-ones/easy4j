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
package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 从已知产品离线构造分页 SQL。比较不同方言的边界值、占位符顺序和原查询的可重复渲染行为。
 * 仅执行检查使用 H2，连接由 ORM 在调用结束后归还。
 */
class PageDialectTest {

    private static final String QUERY = "select id from items where status = ? order by id";

    /**
     * 方言从标识和枚举进入时应保持一致，深分页的偏移量不能因整数溢出而变成负数。
     *
     * @param type 支持 LIMIT 的内置产品
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {
            "MYSQL", "MARIADB", "POSTGRE_SQL", "OPEN_GAUSS", "DORIS", "STARROCKS", "SQLITE"
    })
    void rendersDeepPageWithProductSyntax(DbType type) {
        var query = new SQL().SELECT("id").FROM("items").WHERE("status = ?").ORDER_BY("id");
        var page = new Page<>(Integer.MAX_VALUE, 2);
        String suffix = type == DbType.MYSQL || type == DbType.MARIADB
                ? " limit 4294967292,2" : " limit 2 offset 4294967292";
        assertEquals(QUERY + suffix, query.page(PageDialect.of(type), page));
        assertEquals(QUERY + suffix, query.page(PageDialect.of(type.getDb()), page));
        assertEquals(QUERY, query.toString());
    }

    /**
     * 验证未知模式下的 H2 标准语法、Db2 首尾页语法及 Oracle 两层行号边界。
     */
    @Test
    void appliesOfflineDefaultsAndLongBounds() {
        var page = new Page<>(Integer.MAX_VALUE, 2);
        assertEquals(QUERY + " offset 4294967292 rows fetch next 2 rows only",
                PageDialect.of("H2").getPageSql(QUERY, page));
        var db2 = PageDialect.of(DbType.DB2);
        assertEquals(QUERY + " FETCH FIRST 2 ROWS ONLY", db2.getPageSql(QUERY, new Page<>(1, 2)));
        assertEquals(QUERY + " LIMIT 2 OFFSET 4294967292", db2.getPageSql(QUERY, page));
        String oracle = PageDialect.of(DbType.ORACLE).getPageSql(QUERY, page);
        assertTrue(oracle.contains(QUERY));
        assertTrue(oracle.endsWith("rownum < 4294967295 ) where rownum_ >= 4294967293"));
    }

    /**
     * 末尾行注释不能吞掉分页子句或右括号。不同数据库对零和负数的解释不一致，
     * 离线构造时应在生成无界查询前统一拒绝。
     *
     * @param type 各种分页语法对应的代表产品
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {"MYSQL", "POSTGRE_SQL", "H2", "DB2", "ORACLE", "SQL_SERVER"})
    void protectsPagingFromTrailingCommentsAndInvalidSizes(DbType type) {
        var dialect = PageDialect.of(type);
        String sql = dialect.getPageSql(QUERY + " -- end", new Page<>(2, 5));
        assertTrue(sql.contains("-- end\n"), sql);
        assertThrows(IllegalArgumentException.class, () -> dialect.getPageSql(QUERY, new Page<>(1, 0)));
        assertThrows(IllegalArgumentException.class, () -> dialect.getPageSql(QUERY, new Page<>(1, -1)));
        assertThrows(IllegalArgumentException.class, () -> dialect.getPageSql(QUERY, null));
    }

    /**
     * 先离线渲染，再通过 ORM 在真实 H2 内存库中按命名参数执行。
     * 第一页和尾部其余记录都不应混入第二页。
     */
    @Test
    void executesNamedPageAfterLineComment() {
        String page = SQL.of("select x from system_range(1, 8) where x > :min order by x -- tail\n")
                .page(PageDialect.of(DbType.H2), new Page<>(2, 2));
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:page_comments");
        var access = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        var rows = access.queryMapListBySql(page, false, Map.of("min", 1));
        assertEquals(2, rows.size());
        assertEquals(4L, rows.get(0).get("X"));
        assertEquals(5L, rows.get(1).get("X"));
    }

    /**
     * SQL Server 只能移动外层排序，不能把引号、注释、窗口函数里的排序当成外层子句。
     */
    @Test
    void movesOnlyOuterSqlServerOrder() {
        String source = "select id, ' order by text' as label, row_number() over (order by id) as rn "
                + "from items where status = ? /* order by note */";
        String sql = PageDialect.of(DbType.SQL_SERVER)
                .getPageSql(source + " ORDER\n BY id DESC", new Page<>(Integer.MAX_VALUE, 2));
        assertTrue(sql.contains(source));
        assertTrue(sql.contains("over ( order by id DESC)"));
        assertTrue(sql.endsWith("row_number > 4294967292 order by row_number"));
    }

    /**
     * 排序列 id 不应匹配 user_id，也不应匹配同一联表中另一张表的 id 或字符串正文。
     */
    @Test
    void matchesSqlServerAliasByProjectedColumn() {
        String source = "select 'b.id as fake' as label, a.user_id as owner, a.id as left_id, b.id AS right_id "
                + "from items a join items b on a.id = b.user_id order by b.id desc, a.id";
        String page = PageDialect.of(DbType.SQL_SERVER).getPageSql(source, new Page<>(1, 3));
        assertTrue(page.contains("over ( order by right_id desc, left_id)"), page);
    }

    /**
     * 排序参数必须位于过滤参数之后。无论命名参数在分页前还是分页后转换，都保留原顺序。
     */
    @Test
    void keepsSqlServerOrderParametersAfterFilter() {
        var page = new Page<>(2, 4);
        var dialect = PageDialect.of(DbType.SQL_SERVER);
        String query = "select id from items where status = ? order by case when id = ? then 0 else 1 end, id";
        assertEquals(query + " offset 4 rows fetch next 4 rows only", dialect.getPageSql(query, page));
        String named = query.replace("id = ?", "id = :preferred");
        assertEquals(named + " offset 4 rows fetch next 4 rows only", dialect.getPageSql(named, page));
    }

    /**
     * SPI 变种默认继承基础产品分页规则，未知产品不能静默生成其他方言的 SQL。
     */
    @Test
    void resolvesVariantsAndRejectsUnknownTypes() {
        var page = new Page<>(2, 4);
        assertEquals(QUERY + " limit 4,4", PageDialect.of("EJ_TEST_VARIANT").getPageSql(QUERY, page));
        assertThrows(IllegalArgumentException.class, () -> PageDialect.of("unknown_product"));
        assertThrows(IllegalArgumentException.class, () -> PageDialect.of(" "));
        assertThrows(IllegalArgumentException.class, () -> PageDialect.of((DbType) null));
    }
}
