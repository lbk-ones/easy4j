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
package easy4j.infra.dbaccess.orm;

import com.zaxxer.hikari.HikariDataSource;
import easy4j.infra.common.utils.EasyMap;
import easy4j.infra.dbaccess.Config;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.annotations.JdbcColumn;
import easy4j.infra.dbaccess.annotations.JdbcTable;
import easy4j.infra.dbaccess.orm.conditions.FUpdateBuild;
import easy4j.infra.dbaccess.orm.conditions.LogicOperator;
import easy4j.infra.dbaccess.orm.conditions.UpdateBuild;
import easy4j.infra.dbaccess.orm.conditions.WhereBuild;
import easy4j.infra.dbaccess.orm.mapper.OrmMapperScan;
import easy4j.infra.dbaccess.orm.mapper.OrmQuery;
import easy4j.infra.dbaccess.orm.plugin.IObtainTenantId;
import easy4j.infra.dbaccess.orm.plugin.IPlugin;
import easy4j.infra.dbaccess.orm.plugin.LogicDelete;
import easy4j.infra.dbaccess.orm.plugin.TenantId;
import easy4j.infra.dbaccess.orm.plugin.Version;
import lombok.Data;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过 Spring 配置和真实单连接池回归插件协作、主键校验、动态更新及连接归还行为。
 * 每个场景单独创建并关闭数据源，不依赖外部数据库。
 */
class OrmPluginTest {

    /**
     * 带租户、逻辑删除和乐观锁的测试实体，用于验证多种保护条件同时生效。
     */
    @Data
    @JdbcTable(name = "orm_guard")
    public static class Record {
        @JdbcColumn(isPrimaryKey = true)
        private Integer id;
        @TenantId
        private Integer tenantId;
        @LogicDelete(isNumber = true)
        private Integer removed;
        @Version
        private Integer revision;
        private String label;
    }

    /**
     * 使用默认扫描包和按类型注入的 ORM，以标准接口验证实体、默认方法和原生 SQL 查询。
     */
    public interface RecordMapper extends IDBAccessBase<Record> {
        /**
         * 根据当前租户和给定名称查询实体。
         *
         * @param label 完整名称
         * @return 匹配实体，未找到时为空
         */
        default Record findByLabel(String label) {
            return queryOne(WhereBuild.get().eq("label", label));
        }

        /**
         * 手写 SQL 自行声明租户和逻辑删除条件，按顺序绑定参数。
         *
         * @param tenantId 当前租户
         * @param id 实体主键
         * @return 符合约束的实体，未找到时为空
         */
        @OrmQuery("select * from orm_guard where tenant_id = ? and id = ? and removed = 0")
        Record visible(int tenantId, int id);
    }

    /**
     * 未指定扫描包时应在当前配置类所在包寻找 Mapper。
     */
    @OrmMapperScan
    static class MapperConfiguration {
    }

    /**
     * 验证列名与属性名不一致时仍能写回生成键。
     */
    @Data
    @JdbcTable(name = "orm_dynamic")
    public static class Generated {
        @JdbcColumn(name = "row_key", isPrimaryKey = true, autoIncrement = true)
        private Long id;
        private String label;
    }

    /**
     * 记录插件调用，验证重复配置的插件每次只执行一次，异常时也能完成回收。
     */
    static class Probe implements IPlugin {
        int calls;
        int errors;
        int finishes;

        /**
         * 提供配置文件中使用的插件名称。
         *
         * @return 插件名
         */
        @Override
        public String getName() {
            return "probe";
        }

        /**
         * 检查排在前面的超时插件已经应用本次配置。
         *
         * @param context 当前语句上下文
         */
        @Override
        public void beforeExecute(RuntimeContext<?> context) {
            assertEquals(7, context.getQueryTimeoutSeconds());
            calls++;
        }

        /**
         * 记录执行异常，不干预异常向上传递。
         *
         * @param context 失败的语句上下文
         * @param failure 原始异常
         */
        @Override
        public void onError(RuntimeContext<?> context, Throwable failure) {
            errors++;
        }

        /**
         * 记录一次完整操作结束。
         *
         * @param context 完成的操作上下文
         */
        @Override
        public void finish(RuntimeContext<?> context) {
            finishes++;
        }
    }

    /**
     * 逐个比较擦除后的参数和返回类型，实体类参数由绑定接口隐式提供。
     *
     * @throws NoSuchMethodException 实体接口遗漏了通用入口
     */
    @Test
    void boundApiCoversEveryOperation() throws NoSuchMethodException {
        for (var method : IDBAccess.class.getDeclaredMethods()) {
            var params = Arrays.stream(method.getParameterTypes())
                    .filter(type -> type != Class.class).toArray(Class<?>[]::new);
            var bound = IDBAccessBase.class.getMethod(method.getName(), params);
            assertEquals(method.getReturnType(), bound.getReturnType(), method.toString());
        }
    }

    /**
     * 用真实容器绑定配置，跨租户复用同一个 OR 构造器并进行批量操作。
     * 切换租户、冲突版本、空条件和非法分页均不得影响其他记录。
     */
    @Test
    void pluginsProtectReadsAndWrites() {
        try (var pool = new HikariDataSource(); var app = new AnnotationConfigApplicationContext()) {
            pool.setJdbcUrl("jdbc:h2:mem:orm_guard");
            pool.setMaximumPoolSize(1);
            pool.setConnectionTimeout(1000);
            new JdbcTemplate(pool).execute("create table orm_guard (id int primary key, tenant_id int not null, "
                    + "removed int not null, revision int, label varchar(50))");
            var tenant = new AtomicReference<>(1);
            var probe = new Probe();
            app.getDefaultListableBeanFactory().setAllowCircularReferences(false);
            app.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "easy4j.orm.plugins", "tenantIdPlugin,logicDeletePlugin,versionLockPlugin,blockAttackPlugin,"
                            + "pageLimitPlugin,queryTimeoutPlugin,probe,probe",
                    "easy4j.orm.max-page-size", "2",
                    "easy4j.orm.query-timeout-seconds", "7",
                    "easy4j.orm.print-sql-is", "false")));
            app.registerBean(DataSource.class, () -> pool);
            app.registerBean(IObtainTenantId.class, () -> context -> tenant.get());
            app.registerBean(IPlugin.class, () -> probe);
            app.register(Config.class, MapperConfiguration.class);
            app.refresh();
            var mapper = app.getBean(RecordMapper.class);
            for (int i = 1; i <= 2; i++) {
                tenant.set(i);
                var record = new Record();
                record.setId(i);
                record.setRevision(1);
                record.setLabel("initial");
                mapper.save(record);
            }
            assertEquals(2, probe.calls);
            assertEquals(2, probe.finishes);
            assertEquals(2, mapper.findByLabel("initial").getId());
            assertEquals(2, mapper.visible(2, 2).getId());
            assertNull(mapper.visible(2, 1));
            var where = WhereBuild.get().withLogicOperator(LogicOperator.OR).eq("id", 1).eq("id", 2);
            assertEquals(2, mapper.queryOne(where).getId());
            tenant.set(1);
            assertEquals(1, mapper.queryOne(where).getId());
            assertEquals(1, mapper.queryAll().size());
            var page = mapper.queryPage(where, new Page<>(1, 2));
            assertEquals(1, page.getTotal());
            assertEquals(1, page.getRecords(Record.class).get(0).getId());
            assertThrows(AccessException.class, () -> mapper.update(
                    UpdateBuild.get().set(true, "tenant_id", 2).eq("id", 1)));
            assertThrows(AccessException.class, () -> mapper.update(
                    UpdateBuild.get().setSql(true, "tenant_id = ?", 2).eq("id", 1)));
            var invalid = new Record();
            invalid.setId(3);
            invalid.setTenantId(2);
            assertThrows(AccessException.class, () -> mapper.save(invalid));
            var first = mapper.queryByPrimaryKey(1);
            var stale = mapper.queryByPrimaryKey(1);
            first.setLabel("fresh");
            assertEquals(1, mapper.updateById(first, true));
            stale.setLabel("stale");
            assertEquals(0, mapper.updateById(stale, true));
            assertEquals("fresh", mapper.queryByPrimaryKey(1).getLabel());
            assertEquals(1, mapper.update(new FUpdateBuild<Record>()
                    .set(true, Record::getLabel, "lambda").eq(Record::getId, 1)));
            assertEquals(1, mapper.batchUpdateByPrimaryKeys(
                    UpdateBuild.get().set(true, "label", "batch").eq("revision", 2), List.of(1, 2)));
            assertEquals("batch", mapper.queryByPrimaryKey(1).getLabel());
            assertThrows(AccessException.class, mapper::deleteAll);
            assertThrows(AccessException.class, () -> mapper.queryPage(WhereBuild.get(), new Page<>(1, 3)));
            assertThrows(AccessException.class, () -> mapper.batchDeleteByPrimaryKeys(Arrays.asList(1, null)));
            assertEquals(1, mapper.batchDeleteByPrimaryKeys(List.of(1, 2)));
            assertEquals(0, mapper.count(WhereBuild.get()));
            assertEquals(2, new JdbcTemplate(pool).queryForObject("select count(*) from orm_guard", Integer.class));
            tenant.set(2);
            assertEquals("initial", mapper.queryByPrimaryKey(2).getLabel());
            tenant.set(null);
            int finished = probe.finishes;
            int errors = probe.errors;
            assertThrows(AccessException.class, mapper::queryAll);
            assertEquals(finished + 1, probe.finishes);
            assertEquals(errors + 1, probe.errors);
            assertEquals(0, pool.getHikariPoolMXBean().getActiveConnections());
        }
    }

    /**
     * 在同一张表通过实体写入自增键，再通过动态表元数据更新。
     * 主键不完整的行必须跳过，操作结束后外部数据源路由仍然有效。
     */
    @Test
    void generatedKeysAndDynamicUpdates() {
        try (var pool = new HikariDataSource()) {
            pool.setJdbcUrl("jdbc:h2:mem:orm_dynamic");
            pool.setMaximumPoolSize(1);
            pool.setConnectionTimeout(1000);
            var jdbc = new JdbcTemplate(pool);
            jdbc.execute("create table orm_dynamic (row_key bigint generated by default as identity primary key, "
                    + "label varchar(40))");
            var orm = OrmFactory.getInternal(pool, config -> config.setPrintSqlIs(false));
            var row = new Generated();
            row.setLabel("generated");
            ContextHolder.set(pool);
            orm.save(row, Generated.class);
            assertEquals(1L, row.getId());
            assertSame(pool, ContextHolder.getDataSource());
            var missing = new EasyMap<String, Object>(Map.of("LABEL", "ignored"));
            var update = new EasyMap<String, Object>(Map.of("ROW_KEY", 1L, "LABEL", "updated"));
            assertEquals(1, orm.dynamicUpdate(List.of(missing, update), "ORM_DYNAMIC", "PUBLIC", true));
            assertEquals("updated", jdbc.queryForObject("select label from orm_dynamic", String.class));
            assertEquals(0, pool.getHikariPoolMXBean().getActiveConnections());
        } finally {
            ContextHolder.remove();
        }
    }
    /**
     * 外层插件路由到独立数据源，内部查询使用自己的默认库，返回后恢复外层选择。
     * 两个连接池各仅允许借出一个连接，错误复用会导致超时或读取到另一张表的数据。
     */
    @Test
    void nestedRoutesRemainIndependent() {
        try (var outer = new HikariDataSource(); var inner = new HikariDataSource()) {
            outer.setJdbcUrl("jdbc:h2:mem:orm_outer");
            inner.setJdbcUrl("jdbc:h2:mem:orm_inner");
            for (var pool : List.of(outer, inner)) {
                pool.setMaximumPoolSize(1);
                pool.setConnectionTimeout(1000);
                new JdbcTemplate(pool).execute("create table orm_dynamic (row_key bigint primary key, label varchar(40))");
            }
            new JdbcTemplate(outer).execute("insert into orm_dynamic values (1, 'outer')");
            new JdbcTemplate(inner).execute("insert into orm_dynamic values (1, 'inner')");
            var nested = OrmFactory.getInternal(inner, config -> config.setPrintSqlIs(false));
            var routed = OrmFactory.getInternal(inner, config -> config.addPlugin(new IPlugin() {
                /**
                 * 返回测试路由标识。
                 *
                 * @return 插件名
                 */
                @Override
                public String getName() {
                    return "routing";
                }

                /**
                 * 为外层选择独立库。
                 *
                 * @param access 本次调用
                 * @return 外层数据源
                 */
                @Override
                public DataSource getDataSource(Access<?> access) {
                    return outer;
                }

                /**
                 * 外层执行前嵌套查询并确认路由已经恢复。
                 *
                 * @param context 外层语句
                 */
                @Override
                public void beforeExecute(RuntimeContext<?> context) {
                    assertEquals("inner", nested.queryByPrimaryKey(1L, Generated.class).getLabel());
                    assertSame(outer, ContextHolder.getDataSource());
                }
            }));
            assertEquals("outer", routed.queryByPrimaryKey(1L, Generated.class).getLabel());
            assertNull(ContextHolder.getDataSource());
        }
    }
    /**
     * 两列共同定位一条记录，单列值会命中多个业务对象。
     */
    @Data
    @JdbcTable(name = "orm_compound")
    public static class Compound {
        @JdbcColumn(isPrimaryKey = true)
        private Integer ownerId;
        @JdbcColumn(isPrimaryKey = true)
        private Integer itemId;
        private String label;
    }

    /**
     * 缺少复合键的任意一列时拒绝读写，多行复用上下文不能保留上一行的主键条件。
     */
    @Test
    void requireEveryComponentOfTheKey() {
        try (var pool = new HikariDataSource()) {
            pool.setJdbcUrl("jdbc:h2:mem:orm_compound");
            pool.setMaximumPoolSize(1);
            pool.setConnectionTimeout(1000);
            var jdbc = new JdbcTemplate(pool);
            jdbc.execute("create table orm_compound (owner_id int, item_id int, label varchar(20), "
                    + "primary key (owner_id, item_id))");
            jdbc.execute("insert into orm_compound values (1, 1, 'a'), (1, 2, 'b'), (2, 1, 'c')");
            var orm = OrmFactory.getInternal(pool, config -> config.setPrintSqlIs(false));
            var mapper = new DBAccess<>(orm, Compound.class);
            var partial = new Compound();
            partial.setOwnerId(1);
            partial.setLabel("invalid");
            assertNull(mapper.queryById(partial));
            assertEquals(0, mapper.updateById(partial, true));
            assertEquals(0, mapper.deleteById(partial));
            assertThrows(AccessException.class, () -> mapper.queryByPrimaryKey(1));
            assertThrows(AccessException.class, () -> mapper.batchDeleteByPrimaryKeys(List.of(1)));
            var complete = new Compound();
            complete.setOwnerId(1);
            complete.setItemId(2);
            assertEquals("b", mapper.queryById(complete).getLabel());
            var next = new Compound();
            next.setOwnerId(2);
            next.setItemId(1);
            assertEquals(2, mapper.deleteByIds(List.of(complete, partial, next)));
            assertEquals("a", mapper.queryAll().get(0).getLabel());
            assertEquals(0, pool.getHikariPoolMXBean().getActiveConnections());
        }
    }
}
