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

import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import io.github.lbkones.dbaccess.dll.op.impl.sc.CopyDbConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.lbkones.dbaccess.dll.op.DdlPlan.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过真实 H2 内存库验证动态 DDL 的连接生命周期、结构查询和差异预览。
 */
class DynamicDDLTest {
    /**
     * 每个用例独立创建且能够记录连接生命周期的 H2 数据源。
     */
    private TrackingDataSource dataSource;
    /**
     * 保持当前用例的内存库存活的连接。
     */
    private Connection keeper;
    /**
     * 便于初始化测试结构及执行查询断言的 JDBC 模板。
     */
    private JdbcTemplate jdbc;

    /**
     * 为当前用例创建独立内存库，通过保活连接让其他 JDBC 连接共享同一数据库。
     *
     * @throws SQLException 无法建立内存库保活连接
     */
    @BeforeEach
    void openDatabase() throws SQLException {
        dataSource = new TrackingDataSource();
        keeper = dataSource.getConnection();
        jdbc = new JdbcTemplate(dataSource);
    }

    /**
     * 关闭该用例的保活连接，使独立的内存库能够释放。
     *
     * @throws SQLException 关闭保活连接失败
     */
    @AfterEach
    void closeDatabase() throws SQLException {
        keeper.close();
    }

    /**
     * 验证事务感知数据源不会使 DDL 复用业务事务连接。
     * DDL 执行失败及成功后，业务事务中的写入仍可回滚，调用方也不能传入事务连接执行 DDL。
     */
    @Test
    void usesIndependentConnectionAndPreservesBusinessRollback() {
        jdbc.execute("CREATE TABLE BUSINESS (ID INT)");
        var tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        tx.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO BUSINESS VALUES (1)");
            Connection businessConnection = DataSourceUtils.getConnection(dataSource);
            try (DynamicDDL ddl = new DynamicDDL(new TransactionAwareDataSourceProxy(dataSource))) {
                assertNotSame(businessConnection, ddl.getContext().getConnection());
                assertThrows(RuntimeException.class, () -> ddl.getOpSqlCommands().exeDDLStr("CREATE TABLE"));
                assertThrows(IllegalStateException.class, () -> ddl.getOpSqlCommands()
                        .exeDDLStr(businessConnection, "CREATE TABLE NEVER_CREATED (ID INT)", true));
                ddl.getOpSqlCommands().exeDDLStr("CREATE TABLE INDEPENDENT (ID INT)");
            }
            status.setRollbackOnly();
        });
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM BUSINESS", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM INDEPENDENT", Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'NEVER_CREATED'
                """, Integer.class));
    }

    /**
     * 验证同名表和只差下划线的表都不会误匹配，且只读预览不会触发自动执行。
     */
    @Test
    void usesRequestedSchemaAndMatchesUnderscoresLiterally() {
        jdbc.execute("CREATE SCHEMA TENANT");
        jdbc.execute("CREATE TABLE PUBLIC.TEST_ITEM (WRONG_COLUMN INT)");
        jdbc.execute("CREATE TABLE TENANT.TESTXITEM (WRONG_COLUMN INT)");
        try (DynamicDDL ddl = new DynamicDDL(dataSource, "tenant", Item.class)) {
            ddl.getOpConfig().setAutoExeDDL(true);
            DdlPlan preview = ddl.preview();
            assertEquals("TENANT", preview.desired().identity().schema());
            assertNull(preview.actual());
            assertFalse(ddl.getOpSqlCommands().theColumnIsExists(new DDLFieldInfo().setName("WRONG_COLUMN")));
            assertTrue(preview.toSql().contains("TENANT.TEST_ITEM"));
            assertNull(ddl.preview().actual());
            assertTrue(ddl.getOpSqlCommands().autoDDLByJavaClass(true).contains("create table"));
            assertNull(ddl.getOpSqlCommands().autoDDLByJavaClass(true));
            assertTrue(ddl.preview().changes().isEmpty(), () -> ddl.preview().changes().toString());
        }
    }

    /**
     * 验证带引号的模式、表名及列名按原始大小写匹配，表名内部的点也作为名称内容保留。
     */
    @Test
    void preservesQuotedSchemaTableAndColumnNames() {
        jdbc.execute("CREATE SCHEMA \"Tenant_1\"");
        jdbc.execute("CREATE TABLE \"Tenant_1\".\"Mixed.Table\" (\"Case\" INT)");
        var table = new DDLTableInfo().setTableName("\"Mixed.Table\"").setSchema("\"Tenant_1\"").setFieldInfoList(List.of(
                new DDLFieldInfo().setName("\"Case\"").setFieldClass(Integer.class),
                new DDLFieldInfo().setName("\"case\"").setFieldClass(Integer.class)));
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, table)) {
            DdlPlan preview = ddl.preview();
            assertEquals("Mixed.Table", preview.actual().identity().name());
            assertEquals(List.of("case"), preview.changes().stream().map(DdlPlan.Change::objectName).toList());
            ddl.autoDDLByJavaClass(true);
            assertTrue(ddl.preview().changes().isEmpty());
        }
    }

    /**
     * 验证方言在预览中推导大对象类型时不会变更调用方的字段定义或约束选项。
     */
    @Test
    void previewLeavesCallerModelUntouchedWhenDialectInfersALargeObjectType() {
        DDLFieldInfo field = new DDLFieldInfo().setName("BODY").setFieldClass(String.class)
                .setDataLength(Integer.MAX_VALUE).setGenConstraint(true);
        DDLTableInfo table = new DDLTableInfo().setTableName("LARGE_OBJECT").setFieldInfoList(List.of(field));
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, table)) {
            DdlPlan preview = ddl.preview();
            assertEquals("CLOB", preview.desired().columns().get(0).type());
            assertNull(field.getDataType());
            assertTrue(field.isGenConstraint());
            assertEquals(preview, ddl.preview());
            assertNull(ddl.preview().actual());
        }
    }

    /**
     * 验证单表和批量删表按目标模式查找对象，并保留其他模式中的同名表。
     */
    @Test
    void dropsTablesOnlyInTheRequestedSchema() {
        jdbc.execute("CREATE SCHEMA TENANT");
        jdbc.execute("CREATE TABLE PUBLIC.TEST_ITEM (ID INT)");
        jdbc.execute("CREATE TABLE TENANT.TEST_ITEM (ID INT)");
        jdbc.execute("CREATE TABLE TENANT.TESTXITEM (ID INT)");
        try (DynamicDDL ddl = new DynamicDDL(dataSource, "tenant", Item.class)) {
            ddl.dropTableIfExists("TEST_ITEM", true);
            assertNull(ddl.preview().actual());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM TENANT.TESTXITEM", Integer.class));
            assertEquals(1, ddl.dropALlTableIfExists(true).size());
            assertTrue(ddl.dropALlTableIfExists(false).isEmpty());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM PUBLIC.TEST_ITEM", Integer.class));
        }
    }

    /**
     * 通过插入只使用默认值的记录，验证数字默认值及带引号、连续空格和模板字样的文字原样生效。
     * 同时检查实际执行的日志在一行内保留完整 DDL 和默认值内容。
     *
     * @param output 捕获当前用例的控制台日志
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void preservesDefaultLiteralsAndExplicitNumericDefault(CapturedOutput output) {
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, Defaults.class)) {
            String preview = ddl.autoDDLByJavaClass(false);
            assertFalse(output.getOut().contains("execute dynamic DDL"));
            assertEquals(preview, ddl.autoDDLByJavaClass(true));
            assertTrue(preview.contains("\n"));
            String ddlLog = output.getOut().lines()
                    .filter(line -> line.contains("execute dynamic DDL") && line.contains("DDL_DEFAULTS"))
                    .findFirst().orElseThrow();
            assertTrue(ddlLog.contains("DDL is create table PUBLIC.DDL_DEFAULTS"), ddlLog);
            assertTrue(ddlLog.contains("default 'it''s  [DEFAULT]' );"), ddlLog);
            assertTrue(ddlLog.endsWith("COMMENT ON TABLE PUBLIC.DDL_DEFAULTS IS 'Defaults';"), ddlLog);
            jdbc.update("INSERT INTO DDL_DEFAULTS DEFAULT VALUES");
            assertEquals(42, jdbc.queryForObject("SELECT AMOUNT FROM DDL_DEFAULTS", Integer.class));
            assertEquals("it's  [DEFAULT]", jdbc.queryForObject("SELECT LABEL FROM DDL_DEFAULTS", String.class));
            assertTrue(ddl.preview().changes().isEmpty());
        }
    }

    /**
     * 验证复合主键只生成一条约束并保留列顺序，同时检查带引号的表注释和列注释。
     */
    @Test
    void createsOneOrderedPrimaryKeyAndPreservesQuotedComments() {
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, Item.class)) {
            DdlPlan before = ddl.preview();
            assertEquals(List.of("ITEM_ID", "REVISION"), before.desired().primaryKey());
            assertEquals(1, before.toSql().split("PRIMARY KEY", -1).length - 1);
            ddl.getOpSqlCommands().autoDDLByJavaClass(true);
            DdlPlan after = ddl.preview();
            assertEquals(before.desired().primaryKey(), after.actual().primaryKey());
            assertEquals("Customer's items; keep this text", after.actual().comment());
            assertEquals("Customer's  notes", after.actual().columns().get(2).comment());
            assertTrue(after.changes().isEmpty(), () -> after.changes().toString());
        }
    }

    /**
     * 为已有列但缺少索引和注释的表生成差异，执行预览可生成的脚本后再次确认结构一致。
     */
    @Test
    void previewsMissingIndexesAndCommentsOnAPartiallyCreatedTable() {
        jdbc.execute("""
                CREATE TABLE TEST_ITEM (ITEM_ID INT, REVISION INT, NOTES VARCHAR(40), PRIMARY KEY (ITEM_ID, REVISION))
                """);
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, Item.class)) {
            DdlPlan plan = ddl.preview();
            assertEquals(plan, ddl.preview());
            assertEquals(List.of(ADD_INDEX, COLUMN_COMMENT, TABLE_COMMENT).stream().sorted().toList(),
                    plan.changes().stream().map(DdlPlan.Change::kind).sorted().toList());
            assertTrue(ddl.preview().actual().indexes().isEmpty());
            assertNull(ddl.getOpSqlCommands().autoDDLByJavaClass(true));
            ddl.getOpSqlCommands().exeDDLStr(plan.toSql());
            assertTrue(ddl.preview().changes().isEmpty(), () -> ddl.preview().changes().toString());
        }
    }

    /**
     * 验证显式表模型和配置可用于自动补列，已有列属性和主键仍作为人工检查项，额外列仍存在。
     */
    @Test
    void modelSupportsAutomaticAddColumnAndDescribesChangesWithoutDroppingData() {
        jdbc.execute("CREATE SCHEMA TENANT");
        jdbc.execute("CREATE TABLE TENANT.MODEL (ID INT, NAME VARCHAR(10) DEFAULT 'old', LEGACY INT)");
        DDLTableInfo model = new DDLTableInfo().setSchema("tenant").setTableName("MODEL").setFieldInfoList(List.of(
                new DDLFieldInfo().setName("ID").setFieldClass(Integer.class).setPrimary(true),
                new DDLFieldInfo().setName("NAME").setFieldClass(String.class).setDataLength(20).setNotNull(true).setDef("new"),
                new DDLFieldInfo().setName("EXTRA").setFieldClass(Integer.class)));
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, model)) {
            OpConfig config = new OpConfig().setToUpperCase(true);
            ddl.setOpConfig(config);
            assertSame(config, ddl.getContext().getOpConfig());
            DdlPlan plan = ddl.preview();
            assertEquals(List.of(ADD_COLUMN, ALTER_COLUMN, DROP_COLUMN, PRIMARY_KEY),
                    plan.changes().stream().map(DdlPlan.Change::kind).distinct().sorted().toList());
            DdlPlan.Change nameChange = plan.changes().stream().filter(change -> change.objectName().equals("NAME")).findFirst().orElseThrow();
            assertTrue(nameChange.description().contains("VARCHAR(10) -> VARCHAR(20)"));
            assertTrue(nameChange.description().contains("'old' -> 'new'"));
            assertTrue(nameChange.description().contains("nullable true -> false"));
            assertEquals(1, plan.changes().stream().filter(change -> !change.statements().isEmpty()).count());
            assertFalse(ddl.getOpSqlCommands().theColumnIsExists(new DDLFieldInfo().setName("EXTRA")));
            ddl.getOpSqlCommands().autoDDLByJavaClass(true);
            assertTrue(ddl.getOpSqlCommands().theColumnIsExists(new DDLFieldInfo().setName("EXTRA")));
            assertNull(ddl.getOpSqlCommands().autoDDLByJavaClass(false));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(LEGACY) FROM TENANT.MODEL", Integer.class));
        }
    }

    /**
     * 验证反向排序的同名索引会被报告为定义不同，复杂索引在已有表和建表预览中都标为需审阅。
     */
    @Test
    void reportsIndexColumnOrderAndFlagsUnsupportedIndexDefinitionsForReview() {
        jdbc.execute("CREATE TABLE INDEX_ORDER (A INT, B INT)");
        jdbc.execute("CREATE INDEX ORDERED_INDEX ON INDEX_ORDER (B, A)");
        var table = new DDLTableInfo().setTableName("INDEX_ORDER").setFieldInfoList(List.of(
                new DDLFieldInfo().setName("A").setFieldClass(Integer.class),
                new DDLFieldInfo().setName("B").setFieldClass(Integer.class)))
                .setDdlIndexInfoList(List.of(
                        new DDLIndexInfo().setName("ORDERED_INDEX").setKeys(new String[]{"A", "B"}),
                        new DDLIndexInfo().setName("FUNCTION_INDEX").setKeys(new String[]{"ABS(A)"}).setType(IndexType.H2_FUNCTION)));
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, table)) {
            ddl.getOpConfig().setToUpperCase(true);
            DdlPlan preview = ddl.preview();
            assertEquals(List.of("B", "A"), preview.actual().indexes().get(0).keys().stream()
                    .map(TableStructure.Index.Key::expression).toList());
            assertEquals(List.of(ALTER_INDEX, ADD_INDEX), preview.changes().stream().map(DdlPlan.Change::kind).toList());
            assertNull(preview.toSql());
            jdbc.execute("DROP TABLE INDEX_ORDER");
            preview = ddl.preview();
            assertEquals(List.of(CREATE_TABLE, ADD_INDEX), preview.changes().stream().map(DdlPlan.Change::kind).toList());
            assertFalse(preview.toSql().contains("FUNCTION_INDEX"));
        }
    }

    /**
     * 验证同名视图会在预览中形成对象类型冲突，并阻止传统自动执行路径修改它。
     */
    @Test
    void refusesAutomaticDdlAgainstAView() {
        jdbc.execute("CREATE VIEW TEST_ITEM AS SELECT 1 AS ID");
        try (DynamicDDL ddl = new DynamicDDL(dataSource, null, Item.class)) {
            DdlPlan plan = ddl.preview();
            assertEquals(OBJECT_TYPE, plan.changes().get(0).kind());
            assertNull(plan.toSql());
            assertThrows(IllegalStateException.class, () -> ddl.getOpSqlCommands().autoDDLByJavaClass(true));
        }
    }

    /**
     * 验证多个复制目标独立计算名称并使用指定模式，重复复制跳过已存在目标。
     * 目标执行失败后检查目标连接已释放、源上下文和连接仍可用。
     *
     * @throws SQLException 准备测试连接或检查连接状态失败
     */
    @Test
    void copyUsesEachTargetNameAndSchemaAndReleasesTargetWhenExecutionFails() throws SQLException {
        jdbc.execute("CREATE TABLE COPY_A (ID INT PRIMARY KEY, LABEL VARCHAR(20))");
        jdbc.execute("CREATE INDEX COPY_A_LABEL ON COPY_A (LABEL)");
        jdbc.execute("CREATE TABLE COPY_B (ID INT PRIMARY KEY)");
        TrackingDataSource target = new TrackingDataSource();
        try (Connection targetKeeper = target.getConnection(); DynamicDDL ddl = new DynamicDDL(dataSource)) {
            var targetJdbc = new JdbcTemplate(target);
            targetJdbc.execute("CREATE SCHEMA CUSTOM");
            targetJdbc.execute("CREATE TABLE CUSTOM.COPY_A (ORIGINAL_NAME INT)");
            Connection sourceConnection = ddl.getContext().getConnection();
            var config = new CopyDbConfig().setDataSource(target).setSchema("CUSTOM")
                    .setTablePrefix("NEW_").setTableSuffix("_V2").setExe(true);

            assertEquals(2, ddl.getOpSqlCommands().copyDataSourceDDL(new String[]{"COPY_%", "COPY_A"}, null, config).size());
            assertEquals(0, targetJdbc.queryForObject("SELECT COUNT(*) FROM CUSTOM.NEW_COPY_A_V2", Integer.class));
            assertEquals(0, targetJdbc.queryForObject("SELECT COUNT(*) FROM CUSTOM.NEW_COPY_B_V2", Integer.class));
            assertEquals(1, targetJdbc.queryForObject("""
                    SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEXES
                    WHERE TABLE_SCHEMA = 'CUSTOM' AND TABLE_NAME = 'NEW_COPY_A_V2' AND INDEX_TYPE_NAME = 'INDEX'
                    """, Integer.class));
            assertTrue(ddl.getOpSqlCommands().copyDataSourceDDL(new String[]{"COPY_%"}, null, config).isEmpty());

            assertThrows(RuntimeException.class, () -> ddl.getOpSqlCommands()
                    .copyDataSourceDDL(new String[]{"COPY_A"}, null, config.setSchema("DOES_NOT_EXIST")));
            assertTrue(target.connections.get(target.connections.size() - 1).isClosed());
            assertFalse(sourceConnection.isClosed());
            assertSame(sourceConnection, ddl.getContext().getConnection());
            assertEquals("PUBLIC", ddl.getContext().getSchema());
        }
    }

    /**
     * 使用缺少无参构造的实体触发解析失败，验证初始化已经打开的连接被释放。
     *
     * @throws SQLException 检查 JDBC 连接状态失败
     */
    @Test
    void closesConnectionIfEntityParsingFails() throws SQLException {
        int before = dataSource.connections.size();
        assertThrows(RuntimeException.class, () -> new DynamicDDL(dataSource, null, MissingNoArgConstructor.class));
        assertEquals(before + 1, dataSource.connections.size());
        assertTrue(dataSource.connections.get(before).isClosed());
    }

    /**
     * 用于验证联合主键、唯一索引及表和列注释的测试实体。
     */
    @DDLTable(tableName = "TEST_ITEM", comment = "Customer's items; keep this text",
            indexes = @DDLIndex(name = "TEST_ITEM_NOTES", keys = {"NOTES"}, type = IndexType.UNIQUE))
    static class Item {
        @DDLField(name = "ITEM_ID", isPrimary = true)
        Integer id;
        @DDLField(isPrimary = true)
        Integer revision;
        @DDLField(dataLength = 40, comment = "Customer's  notes")
        String notes;
    }

    /**
     * 用于验证注解声明的数字默认值和字符串字面量的测试实体。
     */
    @DDLTable(tableName = "DDL_DEFAULTS")
    static class Defaults {
        @DDLField(defInt = 42)
        int amount;
        @DDLField(def = "it's  [DEFAULT]")
        String label;
    }

    /**
     * 没有无参构造的测试实体，用于触发反射实例化失败。
     */
    @DDLTable(tableName = "INVALID_ENTITY")
    static class MissingNoArgConstructor {
        /**
         * 保留有参构造，使实体无法由无参构造反射创建。
         *
         * @param required 构造时必须提供的非空测试值
         */
        MissingNoArgConstructor(String required) {
            assertNotNull(required);
        }
    }

    /**
     * 记录每次连接创建的测试数据源，用于检查源和目标连接的释放情况。
     */
    private static class TrackingDataSource extends TempDataSource {
        /**
         * 保存所有已建立的连接，供测试检查实际关闭状态。
         */
        private final List<Connection> connections = new ArrayList<>();

        /**
         * 创建带随机库名的 H2 数据源，使各测试之间相互隔离。
         */
        TrackingDataSource() {
            super("org.h2.Driver", "jdbc:h2:mem:ddl_" + UUID.randomUUID(), "sa", "");
        }

        /**
         * 获取实际 H2 连接，并记录连接供生命周期断言使用。
         *
         * @return 已登记的 JDBC 连接
         * @throws SQLException 内存数据库无法建立连接
         */
        @Override
        public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            connections.add(connection);
            return connection;
        }
    }
}
