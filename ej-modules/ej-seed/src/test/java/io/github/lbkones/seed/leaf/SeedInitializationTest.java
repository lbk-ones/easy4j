package io.github.lbkones.seed.leaf;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.dialect.impl.DorisDialect;
import io.github.lbkones.dbaccess.dialect.impl.StarRocksDialect;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证号段和雪花节点表缺少方言脚本时的建表回退、连接释放及失败重试。
 */
class SeedInitializationTest {
    private Set<SqlFileEnums> originalInitialized;

    /**
     * 记录框架公开的初始化汇总，避免测试改变同一 JVM 中其他用例观察到的状态。
     */
    @BeforeEach
    void rememberInitializedItems() {
        originalInitialized = Set.copyOf(OrmInternal.INITED_FILE_PATH);
    }

    /**
     * 还原初始化汇总；各测试使用独立数据源，框架内部缓存按数据源隔离。
     */
    @AfterEach
    void restoreInitializedItems() {
        OrmInternal.INITED_FILE_PATH.clear();
        OrmInternal.INITED_FILE_PATH.addAll(originalInitialized);
    }

    /**
     * 目标方言已有脚本时仍执行原脚本，不因为提供后备实体而改变已有初始化路径。
     *
     * @param output 捕获的初始化日志
     * @throws Exception H2 连接或查询失败
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void keepsExistingDatabaseScripts(CapturedOutput output) throws Exception {
        var source = new TempDataSource("jdbc:h2:mem:seed_existing_scripts@sa:");
        try (var scope = Easy4j.useEnvironment(new MockEnvironment());
             var keeper = source.getConnection();
             var statement = keeper.createStatement()) {
            OrmInternal.initDb(source, List.of(SqlFileEnums.DB_LEAF, SqlFileEnums.DB_SNOW_IP));
            assertTrue(output.getAll().contains("the db/leaf/h2.sql db initialization succeeded"));
            assertTrue(output.getAll().contains("the db/snowip/h2.sql db initialization succeeded"));
            try (var result = statement.executeQuery("select count(*) from sys_leaf_alloc")) {
                assertTrue(result.next());
                assertEquals(0, result.getInt(1));
            }
        }
    }

    /**
     * SQLite 没有模块脚本，实际通过动态 DDL 创建两张表并经 ORM 查询号段表。
     *
     * @throws Exception 测试数据库连接或语句执行失败
     */
    @Test
    void createsMissingTablesAndQueriesLeafTable() throws Exception {
        var source = new DriverManagerDataSource("jdbc:sqlite:file:seed_fallback?mode=memory&cache=shared");
        try (var scope = Easy4j.useEnvironment(new MockEnvironment());
             var keeper = source.getConnection();
             var statement = keeper.createStatement()) {
            OrmInternal.initDb(source, List.of(SqlFileEnums.DB_LEAF, SqlFileEnums.DB_SNOW_IP));
            OrmInternal.initDb(source, List.of(SqlFileEnums.DB_LEAF, SqlFileEnums.DB_SNOW_IP));

            statement.executeUpdate("insert into sys_leaf_alloc (biz_tag, max_id, step) values ('order', 100, 10)");
            statement.executeUpdate("insert into sys_work_ip (ip, num) values ('127.0.0.1', 1)");
            var orm = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
            var rows = orm.queryAll(LeafAllocDomain.class);
            assertEquals(1, rows.size());
            assertEquals("order", rows.get(0).getBizTag());
            assertEquals(100L, rows.get(0).getMaxId());
            try (var result = statement.executeQuery("select num from sys_work_ip where ip = '127.0.0.1'")) {
                assertTrue(result.next());
                assertEquals(1, result.getInt(1));
            }
        }
    }

    /**
     * 检查分析库从后备模型生成的键模型和分桶配置，不依赖外部数据库服务。
     *
     * @throws Exception 测试连接读取失败
     */
    @Test
    void rendersSeedTablesForAnalyticalDatabases() throws Exception {
        var source = new DriverManagerDataSource("jdbc:sqlite:file:seed_render?mode=memory&cache=shared");
        try (var keeper = source.getConnection()) {
            for (Class<?> model : List.of(SeedSqlFileSpi.LeafTable.class, SeedSqlFileSpi.WorkerTable.class)) {
                try (var ddl = new DynamicDDL(source, null, model)) {
                    var context = ddl.getContext();
                    context.setDbType("doris").setDialect(new DorisDialect(context.getConnection()));
                    String doris = ddl.getCreateTableDDL();
                    assertTrue(doris.contains("UNIQUE KEY"), doris);
                    assertTrue(doris.contains("DISTRIBUTED BY HASH"), doris);
                    context.setDbType("starrocks").setDialect(new StarRocksDialect(context.getConnection()));
                    String starrocks = ddl.getCreateTableDDL();
                    assertTrue(starrocks.contains("PRIMARY KEY"), starrocks);
                    assertTrue(starrocks.contains("DISTRIBUTED BY HASH"), starrocks);
                }
            }
        }
    }

    /**
     * 缺少方言脚本时先归还脚本连接；建表连接失败不能标记完成，恢复后可重试。
     *
     * @throws Exception 模拟数据源读取元数据失败
     */
    @Test
    void retriesFallbackAfterConnectionFailure() throws Exception {
        synchronized (OrmInternal.INIT_DB_FILE_PATH) {
            Set<SqlFileEnums> original = Set.copyOf(OrmInternal.INITED_FILE_PATH);
            String url = "jdbc:sqlite:file:seed_retry?mode=memory&cache=shared";
            var source = new FailingOnceDataSource(url);
            try (var scope = Easy4j.useEnvironment(new MockEnvironment());
                 var keeper = DriverManager.getConnection(url)) {
                OrmInternal.INITED_FILE_PATH.remove(SqlFileEnums.DB_LEAF);
                assertThrows(IllegalStateException.class,
                        () -> OrmInternal.initDb(source, List.of(SqlFileEnums.DB_LEAF)));
                assertFalse(OrmInternal.INITED_FILE_PATH.contains(SqlFileEnums.DB_LEAF));
                assertTrue(source.firstConnection.isClosed());

                OrmInternal.initDb(source, List.of(SqlFileEnums.DB_LEAF));

                assertTrue(OrmInternal.INITED_FILE_PATH.contains(SqlFileEnums.DB_LEAF));
                try (var statement = keeper.createStatement();
                     var result = statement.executeQuery("select count(*) from sys_leaf_alloc")) {
                    assertTrue(result.next());
                    assertEquals(0, result.getInt(1));
                }
            } finally {
                OrmInternal.INITED_FILE_PATH.clear();
                OrmInternal.INITED_FILE_PATH.addAll(original);
            }
        }
    }

    /**
     * 第二次借用连接时模拟故障，以验证脚本连接与动态 DDL 连接之间的释放顺序。
     */
    private static class FailingOnceDataSource extends DriverManagerDataSource {
        private int connectionCount;
        private Connection firstConnection;

        /**
         * 使用与测试保活连接相同的内存库地址。
         *
         * @param url SQLite 测试数据库地址
         */
        private FailingOnceDataSource(String url) {
            super(url);
        }

        /**
         * 首次返回脚本连接，第二次确认其已归还并模拟 DDL 借用失败，后续正常连接。
         *
         * @return 测试数据库连接，调用方负责关闭
         * @throws SQLException 模拟一次连接失败或真实连接失败
         */
        @Override
        public Connection getConnection() throws SQLException {
            connectionCount++;
            if (connectionCount == 2) {
                assertTrue(firstConnection.isClosed());
                throw new SQLException("模拟建表连接失败");
            }
            Connection connection = super.getConnection();
            if (connectionCount == 1) {
                firstConnection = connection;
            }
            return connection;
        }
    }
}
