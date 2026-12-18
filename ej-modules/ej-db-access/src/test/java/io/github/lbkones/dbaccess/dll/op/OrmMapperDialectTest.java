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

import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.orm.*;
import io.github.lbkones.dbaccess.orm.conditions.*;
import io.github.lbkones.dbaccess.orm.mapper.*;
import lombok.Data;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 复用动态 DDL 的本机数据库夹具，实际扫描接口并执行同一组 JDBC 操作。
 * 只有本用例成功新建的测试表才会在结束时删除，既有同名表会导致创建失败。
 */
class OrmMapperDialectTest {
    /**
     * 使用显式主键，使不同数据库可以直接比较入库的行顺序及更新结果。
     */
    @Data
    @JdbcTable(name = "ej_orm_mapper_probe")
    public static class Entry {
        @JdbcColumn(isPrimaryKey = true)
        private Integer id;
        private String itemName;
    }

    /**
     * 多级泛型基类本身不能作为具体 Bean 注册。
     *
     * @param <T> 业务实体
     */
    interface Parent<T> extends IDBAccessBase<T> {
        /**
         * 演示使用默认方法组合基础接口。
         *
         * @param id 主键
         * @return 实体或空
         */
        default T find(int id) {
            return queryByPrimaryKey(id);
        }

        /**
         * 通过具体接口的绑定类型解析泛型返回值。
         *
         * @param id 查询起始编号
         * @return 编号不小于指定值的列表
         */
        @OrmQuery("select * from ej_orm_mapper_probe where id >= ? order by id")
        List<T> fromId(int id);
    }

    /**
     * 通过泛型父接口继承所有 CRUD，并声明应用扩展方法。
     */
    interface ProbeMapper extends Parent<Entry> {
        /**
         * 由测试注册的扩展解析器提供实现。
         *
         * @return 业务实体名称
         */
        String entityName();
    }

    /**
     * 显式按包标记类扫描，选择指定的 ORM 实例。
     */
    @Configuration(proxyBeanMethods = false)
    @OrmMapperScan(basePackageClasses = ProbeMapper.class, dbAccessRef = "probeAccess")
    static class MapperConfig {
    }

    /**
     * 验证默认方法、泛型注解查询、可变参数、条件批量操作、分页和 Spring 回滚。
     *
     * @param database 默认 H2，使用 ddl-docker 时增加五种真实数据库
     * @throws Exception JDBC 建表或清理失败
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("io.github.lbkones.dbaccess.dll.op.DynamicDDLDialectTest#databases")
    void exercisesMapper(DynamicDDLDialectTest.Database database) throws Exception {
        var source = database.dataSource();
        try (var keeper = source.getConnection(); var sql = keeper.createStatement()) {
            sql.execute("create table ej_orm_mapper_probe (id integer not null primary key, item_name varchar(64))");
            try (var app = new AnnotationConfigApplicationContext()) {
                var orm = OrmFactory.getInternal(source, config -> config.setInTransaction(true).setPrintSqlIs(false));
                app.registerBean("probeAccess", IDBAccess.class, () -> orm);
                app.registerBean("otherAccess", IDBAccess.class, () -> org.mockito.Mockito.mock(IDBAccess.class));
                app.registerBean(OrmMethodResolver.class, () -> (type, entity, method, access) ->
                        method.getName().equals("entityName") ? (proxy, called, args) -> entity.getSimpleName() : null);
                app.register(MapperConfig.class);
                app.refresh();
                var mapper = app.getBean(ProbeMapper.class);
                assertSame(mapper, app.getBean("probeMapper"));
                assertEquals("Entry", mapper.entityName());
                assertEquals(mapper, mapper);
                assertTrue(mapper.toString().contains("ProbeMapper"));
                var entries = IntStream.rangeClosed(1, 15).mapToObj(i -> {
                    var entry = new Entry();
                    entry.setId(i);
                    entry.setItemName("item" + i);
                    return entry;
                }).toList();
                assertEquals(15, mapper.batchSave(entries, 4));
                assertEquals("item11", mapper.find(11).getItemName());
                assertEquals("item11", mapper.queryById(entries.get(10)).getItemName());
                assertNull(mapper.queryById(new Entry()));
                assertEquals(5, mapper.fromId(11).size());
                assertEquals(1, mapper.queryMapListBySql(
                        "select id from ej_orm_mapper_probe where id = ? and item_name = ?", true, 11, "item11").size());
                var page = mapper.queryPage(WhereBuild.get().asc("id"), new Page<>(2, 4));
                assertEquals(15, page.getTotal());
                assertEquals(5, page.getRecords(Entry.class).get(0).getId());
                var update = UpdateBuild.get().set(true, "item_name", "changed").eq("item_name", "item2");
                assertEquals(1, mapper.batchUpdateByPrimaryKeys(update, List.of(1, 2, 3), 2));
                assertEquals("item1", mapper.find(1).getItemName());
                assertEquals("changed", mapper.find(2).getItemName());
                var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
                tx.executeWithoutResult(status -> {
                    var single = new Entry();
                    single.setId(16);
                    single.setItemName("single");
                    mapper.save(single);
                    assertEquals("single", mapper.find(16).getItemName());
                    assertEquals(2, mapper.batchDeleteByPrimaryKeys(List.of(1, 2, 2), 1));
                    assertNull(mapper.find(2));
                    status.setRollbackOnly();
                });
                assertEquals(15, mapper.count(WhereBuild.get()));
                /*
                 * 强制在第二批触发唯一键冲突，独立批处理必须一起回滚第一批的成功写入。
                 */
                var pending = new Entry();
                pending.setId(16);
                pending.setItemName("pending");
                assertThrows(org.springframework.dao.DataAccessException.class,
                        () -> mapper.batchSave(List.of(pending, entries.get(0)), 1));
                assertNull(mapper.find(16));
                assertEquals(0, mapper.batchDeleteByPrimaryKeys(List.of()));
                assertEquals(0, mapper.deleteById(new Entry()));
                assertEquals(15, mapper.queryAll().size());
            } finally {
                sql.execute("drop table ej_orm_mapper_probe");
            }
        }
    }
    /**
     * 使用独立列名检查驱动返回真实列名、通用键名或序号时的自增键回填。
     */
    @Data
    @JdbcTable(name = "ej_orm_key_probe")
    public static class Generated {
        @JdbcColumn(name = "row_key", isPrimaryKey = true, autoIncrement = true)
        private Long id;
        private String itemName;
    }

    /**
     * 对各数据库使用本地方言创建自增列，验证生成键可以立即参与下一次按主键查询。
     *
     * @param database 测试数据库，默认只运行内存库
     * @throws Exception 建表或回收本次创建的测试表失败
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("io.github.lbkones.dbaccess.dll.op.DynamicDDLDialectTest#databases")
    void generatedKey(DynamicDDLDialectTest.Database database) throws Exception {
        var source = database.dataSource();
        String identity = switch (database) {
            case MYSQL -> "bigint not null auto_increment";
            case SQL_SERVER -> "bigint identity(1,1) not null";
            case ORACLE -> "number(19) generated by default as identity";
            case DB2 -> "bigint not null generated by default as identity";
            default -> "bigint generated by default as identity";
        };
        try (var keeper = source.getConnection(); var sql = keeper.createStatement()) {
            sql.execute("create table ej_orm_key_probe (row_key " + identity + " primary key, item_name varchar(64))");
            try {
                var orm = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
                var item = new Generated();
                item.setItemName("generated");
                orm.save(item, Generated.class);
                assertNotNull(item.getId());
                assertEquals("generated", orm.queryByPrimaryKey(item.getId(), Generated.class).getItemName());
            } finally {
                sql.execute("drop table ej_orm_key_probe");
            }
        }
    }
}
