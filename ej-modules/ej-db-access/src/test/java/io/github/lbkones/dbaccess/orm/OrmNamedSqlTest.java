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

import com.zaxxer.hikari.HikariDataSource;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.OrmPluginTest.Generated;
import io.github.lbkones.dbaccess.orm.conditions.FUpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.dbaccess.orm.mapper.OrmMapperScan;
import io.github.lbkones.dbaccess.orm.mapper.OrmParam;
import io.github.lbkones.dbaccess.orm.mapper.OrmQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过真实 Mapper、通用入口和条件构造器验证命名绑定。每个测试独占一个 H2 库，
 * 单连接池可同时检查异常、分页和读取首行时是否归还资源。
 */
class OrmNamedSqlTest {

    /**
     * 同时覆盖显式命名、编译器保留参数名和直接传入 Map 的查询。
     */
    interface NamedMapper extends IDBAccessBase<Generated> {

        /**
         * 先声明行号再声明名称，查询文本故意交换顺序并重复名称。
         *
         * @param key 起始行号
         * @param name 需要匹配的标签
         * @return 找到的第一条记录，未命中时为空
         */
        @OrmQuery("select * from orm_dynamic where label = :name and row_key >= :min and :name is not null order by row_key")
        Optional<Generated> find(@OrmParam("min") long key, @OrmParam("name") String name);

        /**
         * 按集合筛选后读取首列。
         *
         * @param params 含 ids 的参数表
         * @return 按主键排序的标签
         */
        @OrmQuery("select label from orm_dynamic where row_key in (:ids) order by row_key")
        List<String> labels(Map<String, ?> params);

        /**
         * 通过保留的参数名执行聚合。
         *
         * @param label 需要统计的标签
         * @return 对应记录数
         */
        @OrmQuery("select count(*) from orm_dynamic where label = :label")
        long matching(String label);
    }

    /**
     * 启用当前包 Mapper 扫描，验证绑定的实体和扩展查询可以同时使用。
     */
    @OrmMapperScan
    static class MapperConfig {
    }

    private final HikariDataSource pool = new HikariDataSource();
    private final AnnotationConfigApplicationContext app = new AnnotationConfigApplicationContext();
    private IDBAccess access;
    private NamedMapper mapper;

    /**
     * 创建两组数据，第一组含两行，便于区分总行数、分组数及首组行数。
     */
    @BeforeEach
    void start() {
        pool.setJdbcUrl("jdbc:h2:mem:");
        pool.setMaximumPoolSize(1);
        pool.setConnectionTimeout(1000);
        var jdbc = new JdbcTemplate(pool);
        jdbc.execute("create table orm_dynamic (row_key bigint primary key, label varchar(80))");
        jdbc.execute("insert into orm_dynamic values (1,'one'), (2,'one'), (3,'two'), (4,'three')");
        access = OrmFactory.getInternal(pool, config -> config.setPrintSqlIs(false));
        app.registerBean(IDBAccess.class, () -> access);
        app.register(MapperConfig.class);
        app.refresh();
        mapper = app.getBean(NamedMapper.class);
    }

    /**
     * 校验用例归还了唯一的连接，再按持有顺序逆序关闭资源。
     */
    @AfterEach
    void close() {
        try (pool; app) {
            assertEquals(0, pool.getHikariPoolMXBean().getActiveConnections());
        }
    }

    /**
     * 验证同一命名查询可复用模板且没有保留上次绑定的值或列表长度。
     */
    @Test
    void bindsNamesAcrossMapperAndDirectQueries() {
        assertEquals(2L, mapper.find(2, "one").orElseThrow().getId());
        assertTrue(mapper.find(3, "one").isEmpty());
        assertEquals(2L, mapper.matching("one"));
        assertEquals(List.of("one", "three"), mapper.labels(Map.of("ids", new long[]{1, 4})));
        assertEquals(List.of("two"), mapper.labels(Map.of("ids", List.of(3))));
        String sql = new SQL().SELECT("row_key", "label").FROM("orm_dynamic")
                .WHERE("label = :name").ORDER_BY("row_key").toString();
        assertEquals(2, mapper.query(sql, Map.of("name", "one")).size());
        assertEquals(1L, access.queryOne(sql, Generated.class, Map.of("name", "one")).getId());
        assertEquals(2, mapper.queryMapListBySql(sql, true, Map.of("name", "one")).size());
        assertEquals("two", access.queryOne("select label from orm_dynamic where row_key = ?", String.class, 3));
        assertEquals(4, access.queryOne("select count(*) from orm_dynamic", Integer.class));
        assertNull(access.queryOne("select cast(null as varchar)", String.class));
    }

    /**
     * SQL 中的值即使包含引号和占位符也必须按普通数据处理。失败后仍可使用同一连接。
     */
    @Test
    void composesNamedAndPositionalFragmentsWithoutInterpolation() {
        String value = "O'Brien :name ?";
        assertEquals(1, mapper.update(UpdateBuild.get()
                .setSql(true, "label = :name", Map.of("name", value))
                .sql("row_key in (:ids)", Map.of("ids", List.of(2, 3)))
                .eq("label", "one")));
        assertEquals(value, mapper.queryByPrimaryKey(2L).getLabel());
        assertEquals("two", mapper.queryByPrimaryKey(3L).getLabel());
        assertThrows(AccessException.class, () -> mapper.query("select :missing", Map.of()));
        assertThrows(AccessException.class, () -> mapper.query(WhereBuild.get()
                .sql("row_key in (:ids)", Map.of("ids", List.of()))));
        assertEquals(4, mapper.count(WhereBuild.get()));
    }

    /**
     * 同一列重复设置增量时只绑定首个数值。再用 Lambda 构造器验证命名 SET 和条件的次序。
     */
    @Test
    void bindsNumericDeltasBeforeWhereAndSharesAssignmentRules() {
        assertEquals(1, mapper.update(UpdateBuild.get()
                .setIncrBy(true, "row_key", BigDecimal.TEN)
                .setIncrBy(true, "row_key", 20)
                .eq("row_key", 4L)));
        assertEquals("three", mapper.queryByPrimaryKey(14L).getLabel());
        assertEquals(1, mapper.update(FUpdateBuild.get(Generated.class)
                .setSql(true, "label = :next", Map.of("next", "changed"))
                .eq(Generated::getLabel, "three")));
        assertEquals(1, mapper.update(UpdateBuild.get()
                .setDecrBy(true, "row_key", 10)
                .sql("label = :label", Map.of("label", "changed"))));
        assertEquals("changed", mapper.queryByPrimaryKey(4L).getLabel());
    }

    /**
     * 同一原生片段内的两个分支都应受后续主键限制，避免误改同名的其他行。
     */
    @Test
    void confinesRawAlternativesToTheSelectedKey() {
        assertEquals(1, mapper.update(UpdateBuild.get()
                .set(true, "label", "updated")
                .sql("label = :a or label = :b", Map.of("a", "one", "b", "two"))
                .eq("row_key", 3L)));
        assertEquals(2L, mapper.matching("one"));
        assertEquals("updated", mapper.queryByPrimaryKey(3L).getLabel());
    }

    /**
     * 同一包装器循环执行统计和取数，检查显式别名被预留、参数按 ON 和 WHERE 排列，
     * 且构造器未将已经定界的列或自动别名写回输入。
     */
    @Test
    void repeatableJoinPreservesOriginalColumnsAndBindings() {
        var left = SqlItem.of("row_key", Generated.class, "row_key", "label");
        var right = SqlItem.of("row_key", "a", Generated.class,
                WhereBuild.get().sql("a.label = :name", Map.of("name", "one")), "");
        var join = new SqlWrapper(left, SqlItem.leftJoin(), right)
                .where(WhereBuild.get().sql("a.row_key >= :min", Map.of("min", 2)));
        assertEquals(1L, mapper.queryPageJoin(join, new Page<>(1, 1)).getTotal());
        assertEquals(2L, mapper.queryJoin(join).get(0).getId());
        assertEquals(1, mapper.queryMapJoin(join, true).size());
        assertNull(left.getName());
        assertNull(left.getTableName());
        assertArrayEquals(new String[]{"row_key", "label"}, left.getPickArgs());
        assertThrows(AccessException.class, () -> mapper.queryJoin(new SqlWrapper(left, right)));
    }

    /**
     * 统计与取数均按分组处理，排序只进入取数语句，清空后不保留 HAVING 和尾部。
     */
    @Test
    void countsGroupsAndResetsConditions() {
        var group = WhereBuild.get();
        group.select("label").groupBy("label").asc("label");
        var page = mapper.queryPage(group, new Page<>(1, 2));
        assertEquals(3, page.getTotal());
        assertEquals(2, page.getRecords(Generated.class).size());
        group.having("label", "two");
        assertEquals(1, mapper.count(group));
        group.last("limit 1");
        group.clear();
        assertEquals(4, mapper.query(group).size());
        assertFalse(mapper.exists(WhereBuild.get().in("row_key", List.of())));
    }
}
