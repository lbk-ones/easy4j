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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.domain.OperationLogs;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.conditions.*;
import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.dbaccess.orm.conditions.wd.WdLong;
import io.github.lbkones.dbaccess.orm.plugin.impl.LogicDeletePlugin;
import io.github.lbkones.dbaccess.orm.plugin.impl.VersionLockPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import javax.sql.DataSource;

import java.sql.Connection;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;


/**
 * 已完成六种数据库的测试 mysql,postgresql,oracle,sqlserver,db2,h2
 */
class DBAccessImplTest {

    IDBAccess idbAccess;
    DynamicDDL dynamicDDL = null;

    Dialect dialect;
    String dbType;

    AccessConfig accessConfig;

    @BeforeEach
    synchronized void setUp() {

        DataSource dataSource = getH2DataSource();
        accessConfig = new AccessConfig();
        accessConfig.addPlugin(new VersionLockPlugin());
        accessConfig.addPlugin(new LogicDeletePlugin());
        accessConfig.setH2AutoUpperCase(false);
        accessConfig.setIgnoreEscape(true);
        accessConfig.setDataSource(dataSource);
        accessConfig.setOnlyPrintSlowSql(false);
        idbAccess = new DBAccessImpl(accessConfig);
        dynamicDDL = new DynamicDDL(dataSource, null, OperationLogs.class);
        Connection connection = dynamicDDL.getOpContext().getConnection();
        String s = dynamicDDL.autoDDLByJavaClass(true);
        if (s != null) {
            System.out.println("create table ->" + s);
        }
        dialect = DialectFactory.get(connection);
        dbType = dialect.getDbType();
        int majorVersion = dialect.getMajorVersion();
        int minorVersion = dialect.getMinorVersion();
        String productVersion = dialect.getProductVersion();
        System.out.println(majorVersion+","+minorVersion+","+productVersion);
    }

    public String fn(String name) {
        String dbType = accessConfig.getDbType();
        if (accessConfig.isPgAutoLowerCase() && Objects.equals(dbType, DbType.POSTGRE_SQL.getDb())) {
            name = name.toLowerCase();
        }
        if (accessConfig.isOracleAutoUpperCase() && Objects.equals(dbType, DbType.ORACLE.getDb())) {
            name = name.toUpperCase();
        }
        if (accessConfig.isH2AutoUpperCase() && Objects.equals(dbType, DbType.H2.getDb())) {
            name = name.toUpperCase();
        }
        if (accessConfig.isDb2AutoUpperCase() && Objects.equals(dbType, DbType.DB2.getDb())) {
            name = name.toUpperCase();
        }
        if (!accessConfig.isIgnoreEscape()) {
            return dialect.escape(name);
        }
        return name;
    }

    @AfterEach
    synchronized void after() {
        if (dynamicDDL != null) {
            int truncate = idbAccess.truncate(OperationLogs.class);
            System.out.println("截断::" + truncate);
            //dynamicDDL.close();
        }
    }

    /**
     * 从测试库连接简写构建临时数据源，调用方负责关闭取得的连接。
     *
     * @return 当前用例使用的数据源
     */
    public static DataSource getDb2_v12_1_5DataSource() {
        return new TempDataSource("jdbc:db2://localhost:25000/SAMPLE@bokun:986099");
    }

    /**
     * 优先使用测试环境提供的完整 JDBC 简写，旧的主机端口仍按原方言补全库名和参数。
     * 两种地址均可追加凭据，未指定的字段继续读取原有环境变量。
     *
     * @param prefix 对应测试数据库的环境变量前缀
     * @param urlPattern 旧地址使用的 JDBC 模板，唯一占位符为主机端口
     * @return 仅在用例获取连接时才访问远程库的临时数据源
     */
    private static DataSource environmentDataSource(String prefix, String urlPattern) {
        ConnectionString connection = ConnectionString.parse(System.getenv(prefix + "_DB_URL"))
                .withDefaults(System.getenv(prefix + "_DB_USERNAME"), System.getenv(prefix + "_DB_PASSWORD"));
        if (StrUtil.startWithIgnoreCase(connection.url(), "jdbc:")) {
            return new TempDataSource(connection);
        }
        String url = urlPattern.formatted(connection.url());
        return new TempDataSource(new ConnectionString(url, connection.username(), connection.password()));
    }

    /**
     * 读取 MYSQL_DB_URL，旧地址继续使用 ts_schema 及原有的批处理参数。
     *
     * @return MySQL 测试数据源
     */
    public static DataSource getMysql8DataSource() {
        return environmentDataSource("MYSQL",
                "jdbc:mysql://%s/ts_schema?serverTimezone=Asia/Shanghai&characterEncoding=UTF-8"
                        + "&allowPublicKeyRetrieval=true&useSSL=false&rewriteBatchedStatements=true");
    }

    /**
     * 从测试库连接简写构建临时数据源，调用方负责关闭取得的连接。
     *
     * @return 当前用例使用的数据源
     */
    public static DataSource getOracle19cDataSource() {
        return new TempDataSource("jdbc:oracle:thin:@//localhost:1521/orcl@ts_schema:ts_password");
    }

    /**
     * 读取 PG_DB_URL，旧地址继续连接 ts_schema。
     *
     * @return PostgreSQL 测试数据源
     */
    public static DataSource getPg15DataSource() {
        return environmentDataSource("PG", "jdbc:postgresql://%s/ts_schema");
    }

    /**
     * 读取 MS_DB_URL，旧地址继续使用原有的数据库和加密选项。
     *
     * @return SQL Server 测试数据源
     */
    public static DataSource getMs2025DataSource() {
        return environmentDataSource("MS", "jdbc:sqlserver://%s;database=ts_schema;encrypt=false");
    }

    /**
     * 从测试库连接简写构建临时数据源，调用方负责关闭取得的连接。
     *
     * @return 当前用例使用的数据源
     */
    public static DataSource getH2DataSource() {
        return new TempDataSource("jdbc:h2:mem:testdb@sa:");
    }

    @Test
    void save() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 20; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("test" + i);
            operationLogs.setBusinessNo("wtqtq" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setOperatorName("user" + i);
            operationLogs.setSuccess(1);
            operationLogs.setDescription("这是测试0" + i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        List<OperationLogs> save = idbAccess.save(objects, OperationLogs.class);
        assertNotNull(save);
        assertEquals(20, save.size());
        for (OperationLogs operationLogs : save) {
            assertTrue(operationLogs.getId() > 0);
        }
    }

    @Test
    void testSaveSingleRecord() {
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("testSingle");
        operationLogs.setBusinessNo("single001");
        operationLogs.setOperatorId(999L);
        operationLogs.setOperatorName("singleUser");
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        assertNotNull(saved);
        assertNotNull(saved.getId());
        assertTrue(saved.getId() > 0);
        assertEquals("testSingle", saved.getModule());
        assertEquals("single001", saved.getBusinessNo());
    }

    /**
     * 连续单条写入：每次 save 都创建上下文，预热后测试字段/列模板缓存的稳定调用路径。
     * 测量包含连接获取、SQL 执行和提交，不包含数据准备、校验及测试前后的建表/清理。
     * 可用 -Deasy4j.perf.warmup / records / rounds 调整预热条数、每轮条数和轮数。
     */
    @Test
    void testContinuousSavePerformance() {
        var performance = Easy4j.getEjSysPropertiesFromEnv(new StandardEnvironment()).getPerf();
        int warmup = performance.getWarmup();
        int records = performance.getRecords();
        int rounds = performance.getRounds();
        assertTrue(warmup >= 0, "warmup must be non-negative");
        assertTrue(records > 0, "records must be positive");
        assertTrue(rounds > 0, "rounds must be positive");

        String module = "savePerf_" + UUID.randomUUID().toString().replace("-", "");
        Set<Long> ids = new HashSet<>();
        boolean printSql = accessConfig.isPrintSqlIs();
        accessConfig.setPrintSqlIs(false);
        try {
            OperationLogs[] warmupRows = continuousSaveRows(module, 0, warmup);
            for (int i = 0; i < warmupRows.length; i++) {
                warmupRows[i] = idbAccess.save(warmupRows[i], OperationLogs.class);
            }
            verifyContinuousSaveRows(warmupRows, ids);
            long totalNanos = 0;
            for (int round = 1; round <= rounds; round++) {
                OperationLogs[] rows = continuousSaveRows(module, round, records);
                long[] latencies = new long[records];
                long begin = System.nanoTime();
                for (int i = 0; i < records; i++) {
                    long started = System.nanoTime();
                    rows[i] = idbAccess.save(rows[i], OperationLogs.class);
                    latencies[i] = System.nanoTime() - started;
                }
                long elapsed = System.nanoTime() - begin;
                totalNanos += elapsed;

                // 校验不计入耗时，确认连续写入没有丢失数据或复用缓存中的主键值。
                verifyContinuousSaveRows(rows, ids);
                assertEquals((long) warmup + (long) round * records,
                        idbAccess.count(WhereBuild.get().eq("module", module), OperationLogs.class));
                Arrays.sort(latencies);
                long p95 = latencies[(int) Math.ceil(records * 0.95) - 1];
                System.out.printf(Locale.ROOT,
                        "[save-performance] db=%s round=%d/%d records=%d elapsed=%.3f ms throughput=%.2f rows/s avg=%.3f ms p95=%.3f ms%n",
                        dbType, round, rounds, records, elapsed / 1_000_000.0,
                        records * 1_000_000_000.0 / elapsed,
                        elapsed / (1_000_000.0 * records), p95 / 1_000_000.0);
            }
            long measuredRecords = (long) records * rounds;
            System.out.printf(Locale.ROOT,
                    "[save-performance] summary db=%s warmup=%d measuredRecords=%d elapsed=%.3f ms throughput=%.2f rows/s avg=%.3f ms%n",
                    dbType, warmup, measuredRecords, totalNanos / 1_000_000.0,
                    measuredRecords * 1_000_000_000.0 / totalNanos,
                    totalNanos / (1_000_000.0 * measuredRecords));
        } finally {
            accessConfig.setPrintSqlIs(printSql);
        }
    }

    private OperationLogs[] continuousSaveRows(String module, int round, int count) {
        OperationLogs[] rows = new OperationLogs[count];
        for (int i = 0; i < count; i++) {
            OperationLogs row = new OperationLogs();
            row.setModule(module);
            row.setBusinessNo(module + "_" + round + "_" + i);
            row.setOperatorId((long) i);
            row.setOperatorName("performanceUser");
            row.setSuccess(1);
            row.setDescription("continuous save performance");
            row.setCreatedAt(new Date());
            rows[i] = row;
        }
        return rows;
    }

    private void verifyContinuousSaveRows(OperationLogs[] rows, Set<Long> ids) {
        for (OperationLogs row : rows) {
            assertNotNull(row);
            assertNotNull(row.getId());
            assertTrue(row.getId() > 0);
            assertTrue(ids.add(row.getId()), "generated primary keys must be unique");
        }
    }

    @Test
    void deleteByCondition() {
        // First insert test data
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("deleteTest");
            operationLogs.setBusinessNo("del" + i);
            operationLogs.setOperatorId(100L + i);
            //operationLogs.setSuccess(1);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        // Delete by condition
        IWhereBuild whereBuild = WhereBuild.get().eq("module", "deleteTest");
        List<OperationLogs> query = idbAccess.query(whereBuild, OperationLogs.class);
        assertEquals(5, query.size());

        int deleted = idbAccess.delete(whereBuild, OperationLogs.class);

        assertEquals(5, deleted);
    }

    @Test
    void deleteById() {
        // Insert one record
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("deleteByIdTest");
        operationLogs.setBusinessNo("delById001");
        operationLogs.setOperatorId(200L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);
        Long id = saved.getId();

        // Delete by id
        OperationLogs deleteParam = new OperationLogs();
        deleteParam.setId(id);
        int deleted = idbAccess.deleteById(deleteParam, OperationLogs.class);
        assertEquals(1, deleted);

        // Verify deletion
        IWhereBuild whereBuild = WhereBuild.get().eq("id", id);
        long count = idbAccess.count(whereBuild, OperationLogs.class);

        assertEquals(0, count);
    }

    @Test
    void deleteByIds() {
        // Insert multiple records
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        List<Long> insertedIds = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("deleteByIdsTest");
            operationLogs.setBusinessNo("delByIds" + i);
            operationLogs.setOperatorId(300L + i);
            operationLogs.setSuccess(1);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        List<OperationLogs> saved = idbAccess.save(objects, OperationLogs.class);
        saved.forEach(s -> insertedIds.add(s.getId()));
        List<OperationLogs> list = insertedIds.stream().map(e -> {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setId(e);
            return operationLogs;
        }).toList();
        // Delete by ids
        int deleted = idbAccess.deleteByIds(list, OperationLogs.class);

        assertEquals(3, deleted);
    }

    @Test
    void updateByCondition() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("updateConditionTest");
        operationLogs.setBusinessNo("upd001");
        operationLogs.setOperatorId(400L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        // Update by condition
        OperationLogs updateParam = new OperationLogs();
        updateParam.setOperatorName("updatedName");
        updateParam.setSuccess(0);

        IWhereBuild whereBuild = WhereBuild.get().eq("id", saved.getId());
        int updated = idbAccess.update(updateParam, true, whereBuild, OperationLogs.class);
        assertEquals(1, updated);

        // Verify update
        OperationLogs result = idbAccess.queryOne(whereBuild, OperationLogs.class);

        assertEquals("updatedName", result.getOperatorName());
        assertEquals(0, result.getSuccess());
    }

    @Test
    void updateByUpdateBuild() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("updateBuildTest");
        operationLogs.setBusinessNo("upd002");
        operationLogs.setOperatorId(500L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        // Update using UpdateBuild
        IUpdateBuild updateBuild = UpdateBuild.get()
                .setSql(true, fn("operator_name") + " = ?", "updateBuildName")
                .setSql(true, fn("success") + " = ?", 0)
                .eq("id", saved.getId());

        int updated = idbAccess.update(updateBuild, OperationLogs.class);

        OperationLogs query = idbAccess.queryOne(updateBuild, OperationLogs.class);

        assertNotNull(query);
        assertEquals("updateBuildName", query.getOperatorName());
        assertEquals(0, query.getSuccess());
        assertEquals(1, updated);
    }

    @Test
    void updateById() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("updateByIdTest");
        operationLogs.setBusinessNo("upd003");
        operationLogs.setOperatorId(600L);
        operationLogs.setOperatorName("originalName");
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        // Update by id
        OperationLogs updateParam = new OperationLogs();
        updateParam.setId(saved.getId());
        updateParam.setOperatorName("updatedById");
        updateParam.setOperatorId(600L);
        updateParam.setSuccess(0);

        int updated = idbAccess.updateById(updateParam, true, OperationLogs.class);
        assertEquals(1, updated);

        // Verify update
        IWhereBuild whereBuild = WhereBuild.get().eq("id", saved.getId());
        OperationLogs result = idbAccess.queryOne(whereBuild, OperationLogs.class);

        assertEquals("updatedById", result.getOperatorName());
    }

    @Test
    void updateByIds() {
        // Insert multiple records
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("updateByIdsTest");
            operationLogs.setBusinessNo("upd00" + i);
            operationLogs.setOperatorId(700L + i);
            operationLogs.setSuccess(1);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        List<OperationLogs> saved = idbAccess.save(objects, OperationLogs.class);
        saved.forEach(s -> ids.add(s.getId()));

        // Update by ids
        ArrayList<OperationLogs> updateParams = ListTs.newArrayList();
        for (Long id : ids) {
            OperationLogs updateParam = new OperationLogs();
            updateParam.setId(id);
            updateParam.setOperatorName("batchUpdated");
            updateParam.setSuccess(0);
            updateParams.add(updateParam);
        }

        int updated = idbAccess.updateByIds(updateParams, true, OperationLogs.class);

        assertEquals(2, updated);
    }

    @Test
    void queryBySql() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("sqlQueryTest");
        operationLogs.setBusinessNo("sql001");
        operationLogs.setOperatorId(800L);
        operationLogs.setOperatorName("sqlUser");
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        idbAccess.save(operationLogs, OperationLogs.class);

        // Query by sql
        String sql = "SELECT * FROM " + fn("sys_operation_logs") + " WHERE " + fn("module") + " = ? AND " + fn("business_no") + " = ?";
        List<OperationLogs> results = idbAccess.query(sql, OperationLogs.class, "sqlQueryTest", "sql001");


        assertNotNull(results);
        assertTrue(results.size() > 0);
        assertEquals("sqlQueryTest", results.get(0).getModule());
    }

    @Test
    void queryOneBySql() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("sqlQueryOneTest");
        operationLogs.setBusinessNo("sqlOne001");
        operationLogs.setOperatorId(900L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        // Query one by sql
        String sql = "SELECT * FROM " + fn("sys_operation_logs") + " WHERE " + fn("id") + " = ?";
        OperationLogs result = idbAccess.queryOne(sql, OperationLogs.class, saved.getId());


        assertNotNull(result);
        assertEquals(saved.getId(), result.getId());
        assertEquals("sqlQueryOneTest", result.getModule());
    }

    @Test
    void queryMapBySql() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("mapQueryTest");
        operationLogs.setBusinessNo("map001");
        operationLogs.setOperatorId(1000L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        idbAccess.save(operationLogs, OperationLogs.class);

        // Query as map
        String sql = "SELECT * FROM " + fn("sys_operation_logs") + " WHERE " + fn("module") + " = ?";
        List<EasyMap<String, Object>> mapQueryTest = idbAccess.queryMapListBySql(sql, true, "mapQueryTest");


        assertEquals(1, mapQueryTest.size());
        EasyMap<String, Object> stringObjectEasyMap = mapQueryTest.get(0);
        assertTrue(StrUtil.equals("mapQueryTest",stringObjectEasyMap.get("module").toString()));
    }

    @Test
    void queryByWhereBuild() {
        // Insert test data
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("whereQueryTest");
            operationLogs.setBusinessNo("where" + i);
            operationLogs.setOperatorId(1100L + i);
            operationLogs.setSuccess(1);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        // Query by WhereBuild
        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "whereQueryTest")
                .gte("operatorId", 1100L);

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertNotNull(results);
        assertTrue(results.size() >= 3);
    }

    @Test
    void queryOneByWhereBuild() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("whereQueryOneTest");
        operationLogs.setBusinessNo("whereOne001");
        operationLogs.setOperatorId(1200L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);
        // Query one by WhereBuild
        IWhereBuild whereBuild = WhereBuild.get().eq("business_no", "whereOne001");
        OperationLogs result = idbAccess.queryOne(whereBuild, OperationLogs.class);


        assertNotNull(result);
        assertEquals(saved.getId(), result.getId());
    }

    @Test
    void testCount() {
        // Insert test data
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("countTest");
            operationLogs.setBusinessNo("count" + i);
            operationLogs.setOperatorId(1300L + i);
            operationLogs.setSuccess(1);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        // Count
        IWhereBuild whereBuild = WhereBuild.get().eq("module", "countTest");
        long count = idbAccess.count(whereBuild, OperationLogs.class);


        assertEquals(5, count);
    }

    @Test
    void testExists() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("existsTest");
        operationLogs.setBusinessNo("exists001");
        operationLogs.setOperatorId(1400L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        // Check exists
        IWhereBuild whereBuild = WhereBuild.get().eq("business_no", "exists001");
        boolean exists = idbAccess.exists(whereBuild, OperationLogs.class);
        assertTrue(exists);

        // Check non-exists
        IWhereBuild whereNotExists = WhereBuild.get().eq("business_no", "notExist");
        boolean notExists = idbAccess.exists(whereNotExists, OperationLogs.class);

        assertFalse(notExists);
    }

    @Test
    void queryOneMapByWhereBuild() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("mapQueryOneTest");
        operationLogs.setBusinessNo("mapOne001");
        operationLogs.setOperatorId(1500L);
        operationLogs.setOperatorName("mapUser");
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        idbAccess.save(operationLogs, OperationLogs.class);

        // Query one as map
        IWhereBuild whereBuild = WhereBuild.get().eq("business_no", "mapOne001");
        EasyMap<String, Object> result = idbAccess.queryOneMap(whereBuild, OperationLogs.class, true);


        assertNotNull(result);
        assertTrue(result.containsKey("module") || result.containsKey("moduleName"));
    }

    @Test
    void queryPageByWhereBuild() {
        // Insert test data
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 15; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("pageQueryTest");
            operationLogs.setBusinessNo("page" + i);
            operationLogs.setOperatorId(1600L + i);
            operationLogs.setSuccess(1);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        // Query page
        IWhereBuild whereBuild = WhereBuild.get().eq("module", "pageQueryTest").asc("operatorId");
        Page<OperationLogs> page = new Page<>(5);
        page.setPageNo(1);

        PageRes pageRes = idbAccess.queryPage(whereBuild, page, OperationLogs.class);


        assertNotNull(pageRes);
        assertEquals(5, pageRes.getRecords(OperationLogs.class).size());
    }

    @Test
    void testUpdateSkipNull() {
        // Insert test data
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("skipNullTest");
        operationLogs.setBusinessNo("skipNull001");
        operationLogs.setOperatorId(1700L);
        operationLogs.setOperatorName("originalName");
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        // Update with skip null = true
        OperationLogs updateParam = new OperationLogs();
        updateParam.setId(saved.getId());
        updateParam.setOperatorName("newName");
        // operatorIp is null, should be skipped

        IWhereBuild whereBuild = WhereBuild.get().eq("id", saved.getId());
        int updated = idbAccess.update(updateParam, true, whereBuild, OperationLogs.class);
        assertEquals(1, updated);

        // Verify
        OperationLogs result = idbAccess.queryOne(whereBuild, OperationLogs.class);

        assertEquals("newName", result.getOperatorName());
        // originalIp should be null (not updated)
        assertNull(result.getOperatorIp());
    }

    @Test
    void testComplexCondition() {
        // Insert test data
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("complexTest");
            operationLogs.setBusinessNo("complex" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setSuccess(i % 2 == 0 ? 1 : 0);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        // Complex condition: (operatorId >= 2 AND success = 1) OR module = 'other'
        IWhereBuild whereBuild = WhereBuild.get()
                .and(wb -> wb.eq("module", "complexTest").gte("operatorId", 2L).eq("success", 1));

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertNotNull(results);
        assertTrue(results.size() > 0);
    }

    @Test
    void testWhereBuilderNotEqual() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("neTest");
            operationLogs.setBusinessNo("ne" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setSuccess(i == 1 ? 0 : 1);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "neTest")
                .ne("success", 0);

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(2, results.size());
    }

    @Test
    void testDate() {
        // Insert test data
        Date date = new Date();
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("skipNullTest");
        operationLogs.setBusinessNo("skipNull001");
        operationLogs.setOperatorId(1700L);
        operationLogs.setOperatorName("originalName");
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(date);

        idbAccess.save(operationLogs, OperationLogs.class);

        IFWhereBuild<OperationLogs> whereBuild = FWhereBuild.get(OperationLogs.class)
                .or(e -> {
                    e.eq(OperationLogs::getCreatedAt, date);
                    e.gte(OperationLogs::getCreatedAt, date);
                });

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        // mysql 不能精确时间查询 应该是 字段类型为 datetime 没有毫秒 但是 传进去的有毫秒
        assertEquals(1, results.size());
    }

    @Test
    void testWhereBuilderGreaterThan() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("gtTest");
            operationLogs.setBusinessNo("gt" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "gtTest")
                .gt("operatorId", 2L);

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(2, results.size());
    }

    @Test
    void testWhereBuilderLessThan() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("ltTest");
            operationLogs.setBusinessNo("lt" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "ltTest")
                .lt("operatorId", 3L);

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(3, results.size());
    }

    @Test
    void testWhereBuilderBetween() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 10; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("betweenTest");
            operationLogs.setBusinessNo("between" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "betweenTest")
                .between("operatorId", 3L, 7L);

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(5, results.size());
    }

    @Test
    void testWhereBuilderLike() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("likeModuleTest" + i);
            operationLogs.setBusinessNo("like" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .like("module", "ModuleTest");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(3, results.size());
    }

    @Test
    void testWhereBuilderLikeLeft() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("testLikeLeft" + i);
            operationLogs.setBusinessNo("likeLeft" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .likeLeft("module", "testLikeLeft");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(3, results.size());
    }

    @Test
    void testWhereBuilderLikeRight() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("LikeRightTest");
            operationLogs.setBusinessNo("likeRight" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .likeRight("module", "Test");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(3, results.size());
    }

    @Test
    void testWhereBuilderIn() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("inTest");
            operationLogs.setBusinessNo("in" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "inTest")
                .inArray("operatorId", 1L, 2L, 3L);

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(3, results.size());
    }

    @Test
    void testWhereBuilderNotIn() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("notInTest");
            operationLogs.setBusinessNo("notIn" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild iIWhereBuild = WhereBuild.get()
                .eq("module", "notInTest")
                .notIn("operatorId", 1L, 2L);

        List<OperationLogs> results = idbAccess.query(iIWhereBuild, OperationLogs.class);

        assertEquals(3, results.size());
    }

    @Test
    void testWhereBuilderIsNull() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        OperationLogs log1 = new OperationLogs();
        log1.setModule("nullTest");
        log1.setBusinessNo("null1");
        log1.setOperatorId(1L);
        log1.setOperatorName(null);
        log1.setCreatedAt(new Date());
        objects.add(log1);

        OperationLogs log2 = new OperationLogs();
        log2.setModule("nullTest");
        log2.setBusinessNo("null2");
        log2.setOperatorId(2L);
        log2.setOperatorName("testUser");
        log2.setCreatedAt(new Date());
        objects.add(log2);

        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "nullTest")
                .isNull("operatorName");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(1, results.size());
    }

    @Test
    void testWhereBuilderIsNotNull() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        OperationLogs log1 = new OperationLogs();
        log1.setModule("notNullTest");
        log1.setBusinessNo("notNull1");
        log1.setOperatorId(1L);
        log1.setOperatorName(null);
        log1.setCreatedAt(new Date());
        objects.add(log1);

        OperationLogs log2 = new OperationLogs();
        log2.setModule("notNullTest");
        log2.setBusinessNo("notNull2");
        log2.setOperatorId(2L);
        log2.setOperatorName("testUser");
        log2.setCreatedAt(new Date());
        objects.add(log2);

        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "notNullTest")
                .isNotNull("operatorName");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(1, results.size());
    }

    @Test
    void testWhereBuilderOrderBy() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("orderTest");
            operationLogs.setBusinessNo("order" + i);
            operationLogs.setOperatorId((long) (5 - i));
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "orderTest")
                .asc("operatorId");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(5, results.size());
        assertEquals(1L, results.get(0).getOperatorId());
        assertEquals(5L, results.get(4).getOperatorId());
    }

    @Test
    void testWhereBuilderOrderByDesc() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("orderDescTest");
            operationLogs.setBusinessNo("orderDesc" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "orderDescTest")
                .desc("operatorId");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(5, results.size());
        assertEquals(4L, results.get(0).getOperatorId());
        assertEquals(0L, results.get(4).getOperatorId());
    }

    @Test
    void testWhereBuilderOrLogic() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule(i < 2 ? "module1" : "module2");
            operationLogs.setBusinessNo("orTest" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .or(wb -> wb.eq("module", "module1").or(wb2 -> wb2.eq("module", "module2")));

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(5, results.size());
    }

    @Test
    void testWhereBuilderNotLogic() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("notTest");
            operationLogs.setBusinessNo("not" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setSuccess(i == 0 ? 1 : 0);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "notTest")
                .not(wb -> wb.eq("success", 1));

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(2, results.size());
    }

    @Test
    void testUpdateBuildWithSetSql() {
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("updateBuildSqlTest");
        operationLogs.setBusinessNo("ubSql001");
        operationLogs.setOperatorId(2000L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        OperationLogs saved = idbAccess.save(operationLogs, OperationLogs.class);

        IUpdateBuild updateBuild = UpdateBuild.get()
                .set(true, "success", 0)
                .eq("id", saved.getId());

        int updated = idbAccess.update(updateBuild, OperationLogs.class);
        assertEquals(1, updated);


        OperationLogs result = idbAccess.queryOne(updateBuild, OperationLogs.class);

        assertEquals(0, result.getSuccess());
    }

    @Test
    void testConditionalEq() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 3; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule("condEqTest");
            operationLogs.setBusinessNo("condEq" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setSuccess(i % 2);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        boolean addCondition = true;
        IWhereBuild whereBuild = WhereBuild.get()
                .eq("module", "condEqTest")
                .eq(addCondition, "success", 1);

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);
        assertEquals(1, results.size());

        boolean skipCondition = false;
        IWhereBuild whereBuild2 = WhereBuild.get()
                .eq("module", "condEqTest")
                .eq(skipCondition, "success", 1);

        List<OperationLogs> results2 = idbAccess.query(whereBuild2, OperationLogs.class);

        assertEquals(3, results2.size());
    }

    @Test
    void testWhereBuilderNotLike() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 5; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule(i < 2 ? "notLikeMatchTest" : "notLikeOtherTest");
            operationLogs.setBusinessNo("notLike" + i);
            operationLogs.setOperatorId((long) i);
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .notLike("module", "Match");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(3, results.size());

    }

    @Test
    void testWhereBuilderMultipleOrderBy() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        for (int i = 0; i < 6; i++) {
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule(i < 3 ? "multiOrder1" : "multiOrder2");
            operationLogs.setBusinessNo("multiOrder" + i);
            operationLogs.setOperatorId((long) (i % 3));
            operationLogs.setCreatedAt(new Date());
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        IWhereBuild whereBuild = WhereBuild.get()
                .desc("module")
                .asc("operatorId");

        List<OperationLogs> results = idbAccess.query(whereBuild, OperationLogs.class);

        assertEquals(6, results.size());
    }


    @Test
    void deleteByPrimaryKey() {
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("updateBuildSqlTest");
        operationLogs.setBusinessNo("ubSql001");
        operationLogs.setOperatorId(2000L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        idbAccess.save(operationLogs, OperationLogs.class);
        Long id = operationLogs.getId();
        int i = idbAccess.deleteByPrimaryKey(WdLong.v(id), OperationLogs.class);
        assertEquals(1, i);

    }

    @Test
    void queryByPrimaryKey() {
        OperationLogs operationLogs = new OperationLogs();
        operationLogs.setModule("updateBuildSqlTest");
        operationLogs.setBusinessNo("ubSql001");
        operationLogs.setOperatorId(2000L);
        operationLogs.setSuccess(1);
        operationLogs.setCreatedAt(new Date());

        idbAccess.save(operationLogs, OperationLogs.class);
        Long id = operationLogs.getId();
        OperationLogs i = idbAccess.queryByPrimaryKey(id, OperationLogs.class);
        assertNotNull(i);
        assertEquals(id, i.getId());
    }

    @Test
    void queryJoin() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        Date last = null;
        for (int i = 0; i < 6; i++) {
            try {
                TimeUnit.MILLISECONDS.sleep(100L);
            } catch (InterruptedException e) {
            }
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule(i < 3 ? "multiOrder1" : "multiOrder2");
            operationLogs.setBusinessNo("multiOrder" + i);
            operationLogs.setOperatorId((long) (i % 3));
            last = new Date();
            operationLogs.setCreatedAt(last);
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        List<OperationLogs> operationLogs = idbAccess.queryJoin(new SqlWrapper(
                SqlItem.of(OperationLogs::getId, OperationLogs.class)
        ).where(
                FWhereBuild.get(OperationLogs.class)
                        .sql("a." + fn("module") + " = ?", "multiOrder2")
        ), OperationLogs.class);

        assertNotNull(operationLogs);

    }

    @Test
    void queryMapJoin() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        Date last = null;
        for (int i = 0; i < 6; i++) {
            try {
                TimeUnit.MILLISECONDS.sleep(100L);
            } catch (InterruptedException e) {
            }
            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setModule(i < 3 ? "multiOrder1" : "multiOrder2");
            operationLogs.setBusinessNo("multiOrder" + i);
            operationLogs.setOperatorId((long) (i % 3));
            last = new Date();
            operationLogs.setCreatedAt(last);
            objects.add(operationLogs);
        }
        idbAccess.save(objects, OperationLogs.class);

        List<EasyMap<String, Object>> operationLogs = idbAccess.queryMapJoin(new SqlWrapper(
                SqlItem.of(OperationLogs::getId, OperationLogs.class)
        ).where(
                FWhereBuild.get(OperationLogs.class)
                        .sql("a." + fn("module") + " = ?", "multiOrder2")
        ), false);

        assertNotNull(operationLogs);
        assertFalse(operationLogs.isEmpty());
    }



    @Test
    void testBatchSave() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        Date last = null;
        int total = 523;
        for (int i = 0; i < total; i++) {
            OperationLogs operationLogs = new OperationLogs();
            if(!StrUtil.equals(dbType,DbType.ORACLE.getDb()) && !StrUtil.equals(dbType,DbType.DB2.getDb()) && !StrUtil.equals(dbType,DbType.SQL_SERVER.getDb()) ){
                operationLogs.setId((long) (i + 1));
            }
            operationLogs.setModule(i < 3 ? "multiOrder1" : "multiOrder2");
            operationLogs.setBusinessNo("multiOrder" + i);
            operationLogs.setOperatorId((long) (i % 3));
            last = new Date();
            operationLogs.setCreatedAt(last);
            objects.add(operationLogs);
        }
        int i = idbAccess.batchSave(objects, OperationLogs.class);
        assertEquals(total, i);

        IFWhereBuild<OperationLogs> asc = FWhereBuild.get(OperationLogs.class).asc(OperationLogs::getId);
        List<OperationLogs> operationLogs = idbAccess.query(asc,OperationLogs.class);

        //operationLogs.sort(Comparator.comparing(OperationLogs::getId));

        for (int i1 = 0; i1 < operationLogs.size(); i1++) {
            OperationLogs operationLogs1 = operationLogs.get(i1);
            String businessNo = operationLogs1.getBusinessNo();
            Long id = operationLogs1.getId();
            if(StrUtil.equals(dbType,DbType.ORACLE.getDb()) || StrUtil.equals(dbType,DbType.DB2.getDb()) || StrUtil.equals(dbType,DbType.SQL_SERVER.getDb())){
                assertNotNull(id);
                assertNotNull(businessNo);
            }else{
                assertEquals(i1+1, id);
                assertEquals("multiOrder"+i1, businessNo);
            }

        }

    }


    @Test
    void testPageJoinSelect() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        Date last = null;
        int total = 600;
        for (int i = 0; i < total; i++) {
            OperationLogs operationLogs = new OperationLogs();
            if(
                    !StrUtil.equals(dbType,DbType.ORACLE.getDb()) &&
                    !StrUtil.equals(dbType,DbType.DB2.getDb()) &&
                    !StrUtil.equals(dbType,DbType.SQL_SERVER.getDb())
            ){
                operationLogs.setId((long) (i + 1));
            }
            operationLogs.setModule(i < 3 ? "multiOrder1" : "multiOrder2");
            operationLogs.setBusinessNo("multiOrder" + i);
            operationLogs.setOperatorId((long) (i % 3));
            last = new Date();
            operationLogs.setCreatedAt(last);
            objects.add(operationLogs);
        }
        int i = idbAccess.batchSave(objects, OperationLogs.class);
        assertEquals(total, i);

        PageRes operationLogs = idbAccess.queryPageJoin(new SqlWrapper(
                SqlItem.of(OperationLogs::getId, OperationLogs.class,OperationLogs::getId,OperationLogs::getBusinessNo,OperationLogs::getModule)
        ).where(
                FWhereBuild.get(OperationLogs.class)
                        .sql("a." + fn("module") + " = ?", "multiOrder2")
        ),new Page<>(0,30),OperationLogs.class);

        List<OperationLogs> records = operationLogs.getRecords(OperationLogs.class);
        long pageNo = operationLogs.getPageNo();
        long pageSize = operationLogs.getPageSize();
        assertEquals(30,records.size());
        assertEquals(1,pageNo);
        assertEquals(30,pageSize);

    }


    @Test
    void testBatchUpdate() {
        ArrayList<OperationLogs> objects = ListTs.newArrayList();
        Date last = null;
        int total = 633;
        for (int i = 0; i < total; i++) {
            OperationLogs operationLogs = new OperationLogs();
            if(!StrUtil.equals(dbType,DbType.ORACLE.getDb()) && !StrUtil.equals(dbType,DbType.DB2.getDb()) && !StrUtil.equals(dbType,DbType.SQL_SERVER.getDb()) ){
                operationLogs.setId((long) (i + 1));
            }
            operationLogs.setModule(i < 3 ? "multiOrder1" : "multiOrder2");
            operationLogs.setBusinessNo("multiOrder" + i);
            operationLogs.setOperatorId((long) (i % 3));
            last = new Date();
            operationLogs.setCreatedAt(last);
            objects.add(operationLogs);
        }
        int i = idbAccess.batchSave(objects, OperationLogs.class);
        assertEquals(total, i);
        List<Long> list = new ArrayList<>();
        if(StrUtil.equals(dbType,DbType.ORACLE.getDb()) || StrUtil.equals(dbType,DbType.DB2.getDb()) || StrUtil.equals(dbType,DbType.SQL_SERVER.getDb()) ){
            FWhereBuild<OperationLogs> operationLogsFWhereBuild = FWhereBuild.get(OperationLogs.class);
            operationLogsFWhereBuild.select(OperationLogs::getId);
            List<OperationLogs> query = idbAccess.query(operationLogsFWhereBuild, OperationLogs.class);
            for (OperationLogs operationLogs : query) {
                Long id = operationLogs.getId();
                list.add(id);
            }
        }else{
            for (OperationLogs object : objects) {
                Long id = object.getId();
                list.add(id);
            }
        }

        FUpdateBuild<OperationLogs> operationLogsFUpdateBuild = FUpdateBuild.get(OperationLogs.class);
        operationLogsFUpdateBuild.set(true,OperationLogs::getAction,"create");
        operationLogsFUpdateBuild.set(true,OperationLogs::getOperatorUa,"ua-01");
        int i1 = idbAccess.batchUpdateByPrimaryKeys(operationLogsFUpdateBuild, list, OperationLogs.class);
        assertEquals(i, i1);
        int i2 = idbAccess.batchDeleteByPrimaryKeys(list, OperationLogs.class);
        assertEquals(i, i2);

    }
}
