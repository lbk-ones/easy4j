package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.impl.DorisDialect;
import io.github.lbkones.dbaccess.dialect.impl.StarRocksDialect;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.DorisFieldType;
import io.github.lbkones.dbaccess.dll.OpenGaussFieldType;
import io.github.lbkones.dbaccess.dll.StarRocksFieldType;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.op.DdlMetadata;
import io.github.lbkones.dbaccess.dll.op.DdlTestContexts;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.OpSelector;
import io.github.lbkones.dbaccess.dll.op.TableIdentity;
import io.github.lbkones.dbaccess.dll.op.impl.al.DorisOpDdlAlter;
import io.github.lbkones.dbaccess.dll.op.impl.al.StarRocksOpDdlAlter;
import io.github.lbkones.dbaccess.dll.op.impl.cc.DorisOpColumnConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.cc.StarRocksOpColumnConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.idx.DorisOpDdlIndex;
import io.github.lbkones.dbaccess.dll.op.impl.idx.StarRocksOpDdlIndex;
import io.github.lbkones.dbaccess.dll.op.impl.tc.DorisOpTableConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.tc.StarRocksOpTableConstraints;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.sql.TruncateSql;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证识别、真实产品透传、基础语法回退和 SPI 覆盖行为。每例使用独立模拟连接，无需外部数据库。
 */
class DatabaseVariantTest {

    /**
     * 复现驱动共用 URL 和协议名的情形，禁止 URL 中的库名或参数参与产品匹配。
     *
     * @param product 驱动报告的产品
     * @param version 握手版本
     * @return 由用例管理的模拟连接
     * @throws SQLException JDBC 模拟配置失败
     */
    private Connection connection(String product, String version) throws SQLException {
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn(product);
        when(metadata.getDatabaseProductVersion()).thenReturn(version);
        when(metadata.getURL()).thenReturn("jdbc:mysql://localhost:9030/doris?name=starrocks");
        return connection;
    }

    /**
     * 产品名、握手版本已经包含真实信息时不能重复发 SQL，同时禁止跨协议匹配。
     *
     * @param product JDBC 产品名
     * @param version JDBC 版本信息
     * @param expected 期望的真实类型标识
     * @throws SQLException JDBC 模拟失败
     */
    @ParameterizedTest
    @CsvSource({"Apache Doris,4.1,doris", "STARROCKS,3.5,starrocks", "openGauss,7.0,opengauss",
            "MariaDB,11.4.0,mariadb", "MySQL,5.5.5-11.4.0-MariaDB,mariadb",
            "SQLite,3.49.1,sqlite", "sqlite,3.49.1,sqlite",
            "Microsoft SQL Server 2022,16.0,sqlserver", "oracle,19c,oracle", "DB2/LINUXARM64,11.5,db2",
            "MySQL,5.7.99-Doris,doris", "mysql,8.0.33-StarRocks,starrocks",
            "PostgreSQL,9.2.4 (openGauss 6.0),opengauss", "H2,StarRocks,H2"})
    void recognizesMetadata(String product, String version, String expected) throws SQLException {
        var connection = connection(product, version);
        assertEquals(DbType.getDbType(expected).getDb(), JdbcHelper.getDatabaseType(connection));
        assertEquals(JdbcHelper.getDatabaseType(connection), DialectFactory.get(connection).getDbType());
        verify(connection, never()).createStatement();
    }

    /**
     * 旧版方言目录仍需公开原始产品名和 DB2 平台别名。修改返回值不能影响后续方言解析，
     * 仅有 JDBC 驱动映射的产品不能直接启用尚未实现的 ORM 方言。
     *
     * @throws SQLException 模拟连接元数据读取失败
     */
    @Test
    void keepsDialectMappingsIndependentFromDriverCoverage() throws SQLException {
        var mappings = DialectFactory.getDefaultDatabaseTypeMappings();
        assertEquals("db2", mappings.getProperty("DB2/400 SQL"));
        assertEquals("doris", mappings.getProperty("Apache Doris"));
        assertFalse(mappings.containsValue("other"));
        mappings.clear();
        assertEquals("db2", JdbcHelper.getDatabaseType(connection("DB2/400 SQL", "7.5")));
        assertNull(JdbcHelper.getDatabaseType(connection("Apache Derby", "10.17")));
    }

    /**
     * 旧实现可能把未知协议的库名识别为 MySQL。临时数据源缺少驱动时应在加载前失败，
     * 且异常不得包含原始凭据。
     */
    @Test
    void rejectsUnrecognizedProtocolBeforeLoadingDriver() {
        EasyException failure = assertThrows(EasyException.class,
                () -> OrmFactory.getTempDataSource("jdbc:custom://db/mysql@user:secret", null, null));
        assertFalse(failure.getMessage().contains("secret"));
    }

    /**
     * 代理驱动无法读取产品版本时，仍能通过驱动名称识别产品，无需再执行探测语句。
     *
     * @throws SQLException 模拟元数据读取失败
     */
    @Test
    void checksDriverWhenVersionIsUnavailable() throws SQLException {
        var connection = connection("PostgreSQL", null);
        var metadata = connection.getMetaData();
        when(metadata.getDatabaseProductVersion()).thenThrow(new SQLException("没有版本信息"));
        when(metadata.getDriverName()).thenReturn("openGauss JDBC Driver");
        assertEquals("opengauss", JdbcHelper.getDatabaseType(connection));
        verify(connection, never()).createStatement();
    }

    /**
     * 普通协议仅查询一次服务端信息。同一 URL 的不同连接不能互相污染，查询资源由识别器回收。
     *
     * @param product 协议名
     * @param probe 对应协议的探测语句
     * @param signature 服务端响应
     * @param expected 真实产品或未匹配时的原协议
     * @throws SQLException 模拟探测失败
     */
    @ParameterizedTest
    @CsvSource({"MySQL,SELECT @@version_comment,doris version 4.1,doris",
            "MySQL,SELECT @@version_comment,StarRocks 3.2,starrocks",
            "MySQL,SELECT @@version_comment,MariaDB Server,mariadb",
            "MySQL,SELECT @@version_comment,MySQL Community Server,mysql",
            "MySQL,SELECT @@version_comment,openGauss,mysql",
            "PostgreSQL,SELECT version(),(openGauss 7.0) build,opengauss",
            "PostgreSQL,SELECT version(),PostgreSQL 16,postgresql",
            "PostgreSQL,SELECT version(),Doris,postgresql"})
    void probesSharedProtocol(String product, String probe, String signature, String expected) throws SQLException {
        var connection = connection(product, "9.2.4");
        if ("MySQL".equals(product)) {
            when(connection.getMetaData().getDriverName()).thenReturn("MariaDB Connector/J");
        }
        var statement = mock(Statement.class);
        var result = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(probe)).thenReturn(result);
        when(result.next()).thenReturn(true);
        when(result.getString(1)).thenReturn(signature);
        var dialect = DialectFactory.get(connection);
        assertEquals(expected, dialect.getDbType());
        assertEquals(expected, JdbcHelper.getDatabaseType(connection));
        verify(statement).executeQuery(probe);
        verify(result).close();
        verify(statement).close();
        verify(connection, never()).close();
    }

    /**
     * 连接池归还后再次借用同一物理连接，识别结果仍可复用，方言实例始终独立。
     *
     * @throws SQLException 模拟元数据访问失败
     */
    @Test
    void sharesOnlyThePhysicalConnectionIdentity() throws SQLException {
        var physical = mock(Connection.class);
        var first = connection("MySQL", "Doris");
        var next = mock(Connection.class);
        when(first.unwrap(Connection.class)).thenReturn(physical);
        when(next.unwrap(Connection.class)).thenReturn(physical);
        var original = DialectFactory.get(first);
        var reused = DialectFactory.get(next);
        assertNotSame(original, reused);
        assertEquals("doris", reused.getDbType());
        assertEquals("starrocks", JdbcHelper.getDatabaseType(connection("MySQL", "StarRocks")));
        verify(next, never()).getMetaData();
        verify(physical, never()).close();
    }

    /**
     * 部分 StarRocks 版本只返回构建编号，确保二次确认失败时不误报。
     *
     * @param confirmed 厂商函数返回的实际版本
     * @param expected 期望产品标识
     * @throws SQLException 模拟查询失败
     */
    @ParameterizedTest
    @CsvSource({"3.5.21-85fccf8,starrocks", "8.0.33,mysql"})
    void checksBuildNumber(String confirmed, String expected) throws SQLException {
        var connection = connection("MySQL", "8.0.33");
        var first = mock(Statement.class);
        var second = mock(Statement.class);
        var comment = mock(ResultSet.class);
        var version = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(first, second);
        when(first.executeQuery("SELECT @@version_comment")).thenReturn(comment);
        when(comment.next()).thenReturn(true);
        when(comment.getString(1)).thenReturn("3.5.21-85fccf8");
        when(second.executeQuery("SELECT current_version()")).thenReturn(version);
        when(version.next()).thenReturn(true);
        when(version.getString(1)).thenReturn(confirmed);
        assertEquals(expected, JdbcHelper.getDatabaseType(connection));
        verify(second).close();
        verify(version).close();
    }

    /**
     * 版本探测被拒绝时保留基础方言，不切换事务、关闭连接或影响其他数据源。
     *
     * @throws SQLException 模拟元数据读取失败
     */
    @Test
    void fallsBackWhenRestricted() throws SQLException {
        var connection = connection("MySQL", "8.0.33");
        var statement = mock(Statement.class);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenThrow(new SQLException("denied"));
        assertEquals("mysql", JdbcHelper.getDatabaseType(connection));
        assertEquals("select 1 limit 10,10", DialectFactory.get(connection).getPageSql("select 1", new Page<>(2, 10)));
        verify(statement).close();
        verify(connection, never()).setAutoCommit(anyBoolean());
        verify(connection, never()).close();
        assertNull(JdbcHelper.getDatabaseType(connection("Unknown", "4.0")));
    }

    /**
     * 验证外部 SPI 不依赖新增枚举即可同时影响 ORM 和 DDL，未覆盖的操作仍可工作。
     *
     * @throws SQLException 模拟元数据读取失败
     */
    @Test
    void registersExternalProvider() throws SQLException {
        var connection = connection("MySQL", "5.7-EJ_TEST_VARIANT");
        Dialect dialect = DialectFactory.get(connection);
        assertEquals("ej_test_variant", dialect.getDbType());
        assertEquals("`order`", dialect.escape("order"));
        var context = new OpContext().setConnection(connection).setDialect(dialect)
                .setDbType(dialect.getDbType()).setOpConfig(new OpConfig())
                .setDdlTableInfo(new DDLTableInfo().setTableName("example")
                        .setFieldInfoList(List.of(new DDLFieldInfo().setName("id").setFieldClass(Long.class))));
        String sql = OpSelector.selectOpCreateTable(context).getCreateTableDDL();
        assertTrue(sql.contains("id BIGINT"), sql);
        assertTrue(sql.contains("ENGINE=TEST"), sql);
        assertNotSame(OpSelector.selectOpCT(context), OpSelector.selectOpCT(context));
        assertEquals("mysql", DatabaseVariants.baseType(context.getDbType()));
    }

    /**
     * 复合键按键序前置，普通列顺序和原始表模型不变，注释及字段默认值按分析库语法输出。
     *
     * @param type 两种通过 MySQL 协议访问的分析库
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {"DORIS", "STARROCKS"})
    void rendersDistributedTable(DbType type) {
        OpContext context = DdlTestContexts.forDialect(type, type.getDb());
        var first = new DDLFieldInfo().setName("body").setFieldClass(String.class).setLob(true);
        var second = new DDLFieldInfo().setName("order").setFieldClass(Integer.class).setPrimary(true).setIndexSort((short) 2);
        var third = new DDLFieldInfo().setName("id").setFieldClass(Long.class).setPrimary(true).setIndexSort((short) 1);
        var table = new DDLTableInfo().setTableName("entry").setSchema("report").setComment("a'b")
                .setFieldInfoList(List.of(first, second, third));
        context.setDdlTableInfo(table).setSchema("report").setTableName("entry");
        assertEquals(new TableIdentity("report", null, "entry"), DdlMetadata.identity(context, "entry"));
        var renderer = OpSelector.selectOpCreateTable(context);
        String sql = renderer.getCreateTableDDL();
        var columns = OpSelector.selectOpCC(context);
        assertEquals(type == DbType.STARROCKS, columns.sameDataType("VARCHAR(65533)", "STRING"));
        assertFalse(columns.sameDataType("VARCHAR(255)", "STRING"));
        String key = type == DbType.DORIS ? "UNIQUE KEY" : "PRIMARY KEY";
        assertTrue(sql.contains(key + " (id, `order`)"), sql);
        assertTrue(sql.contains("DISTRIBUTED BY HASH (id, `order`)"), sql);
        assertTrue(sql.contains("COMMENT 'a''b'"), sql);
        assertFalse(sql.contains("InnoDB") || sql.contains("CONSTRAINT") || sql.contains("charset"), sql);
        assertTrue(sql.indexOf("id BIGINT") < sql.indexOf("`order` INT"), sql);
        assertTrue(sql.indexOf("`order` INT") < sql.indexOf("body STRING"), sql);
        assertSame(first, table.getFieldInfoList().get(0));
        assertEquals("select 1 limit 5 offset 10", context.getDialect().getPageSql("select 1", new Page<>(3, 5)));
        assertFalse(context.getDialect().supportsGeneratedKeys());
        second.setPrimary(false);
        third.setPrimary(false);
        assertTrue(renderer.getCreateTableDDL().contains("DUPLICATE KEY (`order`)"));
        first.setUnique(true);
        assertThrows(EasyException.class, renderer::getCreateTableDDL);
    }

    /**
     * 两种产品共用 MySQL 握手时，验证识别结果仍路由到各自的方言、列、键模型、变更和索引。
     */
    @Test
    void selectsIndependentDorisAndStarRocksImplementations() {
        var doris = DdlTestContexts.forDialect(DbType.DORIS, "Apache Doris");
        var starRocks = DdlTestContexts.forDialect(DbType.STARROCKS, "StarRocks");

        assertInstanceOf(DorisDialect.class, doris.getDialect());
        assertInstanceOf(StarRocksDialect.class, starRocks.getDialect());
        assertInstanceOf(DorisOpColumnConstraints.class, OpSelector.selectOpCC(doris));
        assertInstanceOf(StarRocksOpColumnConstraints.class, OpSelector.selectOpCC(starRocks));
        assertInstanceOf(DorisOpTableConstraints.class, OpSelector.selectOpCT(doris));
        assertInstanceOf(StarRocksOpTableConstraints.class, OpSelector.selectOpCT(starRocks));
        assertInstanceOf(DorisOpDdlAlter.class, OpSelector.selectOpDdlAlter(doris));
        assertInstanceOf(StarRocksOpDdlAlter.class, OpSelector.selectOpDdlAlter(starRocks));
        assertInstanceOf(DorisOpDdlIndex.class, OpSelector.selectOpIndex(doris));
        assertInstanceOf(StarRocksOpDdlIndex.class, OpSelector.selectOpIndex(starRocks));
        assertNotSame(OpSelector.selectOpCC(doris), OpSelector.selectOpCC(doris));
        assertNotSame(OpSelector.selectOpIndex(starRocks), OpSelector.selectOpIndex(starRocks));
    }

    /**
     * 按产品验证自增起点和单列索引的语法，补列限制仍在发送 SQL 前执行。
     *
     * @param product 通过 MySQL 协议访问的产品
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {"DORIS", "STARROCKS"})
    void appliesProductSpecificIndexAndAutoIncrementRules(DbType product) {
        var context = DdlTestContexts.forDialect(product, product.getDb()).setTableName("entry");
        var index = new DDLIndexInfo().setName("ix_entry_code").setTableName("entry").setKeys(new String[]{"code"});
        var indexRenderer = OpSelector.selectOpIndex(context);
        boolean doris = product == DbType.DORIS;
        assertTrue(indexRenderer.getIndexes(index).contains(doris ? "USING INVERTED" : "USING BITMAP"));
        index.setUsing(doris ? "BITMAP" : "INVERTED");
        assertThrows(EasyException.class, () -> indexRenderer.getIndexes(index));

        var id = new DDLFieldInfo().setName("id").setFieldClass(Long.class).setAutoIncrement(true).setStartWith(20);
        var columns = OpSelector.selectOpCC(context);
        if (doris) {
            assertTrue(columns.getCreateColumnSql(id).contains("BIGINT NOT NULL AUTO_INCREMENT(20)"));
        } else {
            assertThrows(EasyException.class, () -> columns.getCreateColumnSql(id));
        }
        var alter = OpSelector.selectOpDdlAlter(context);
        assertThrows(EasyException.class, () -> alter.addColumn(id));
        var code = new DDLFieldInfo().setName("code").setFieldClass(String.class).setDataLength(24);
        assertTrue(alter.addColumn(code).contains("add column code VARCHAR(24)"));
    }

    /**
     * 验证实体声明与 JDBC 类型采用同一产品枚举，DDL 预览不修改字段原始定义。
     *
     * @param product 通过 MySQL 协议访问的产品
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {"DORIS", "STARROCKS"})
    void resolvesVendorFieldTypesForDdlAndJdbcMetadata(DbType product) {
        var context = DdlTestContexts.forDialect(product, product.getDb());
        var columns = OpSelector.selectOpCC(context);
        var dialect = context.getDialect();
        assertEquals("BOOLEAN", columns.getDataType(new DDLFieldInfo().setFieldClass(Boolean.class)));
        assertEquals("LARGEINT", columns.getDataType(new DDLFieldInfo().setFieldClass(BigInteger.class)));
        assertEquals("DECIMAL(12,0)", columns.getDataType(new DDLFieldInfo().setFieldClass(BigDecimal.class)
                .setDataTypeAttr(new String[]{"12", "0"})));
        var text = new DDLFieldInfo().setFieldClass(String.class).setDataType("VARCHAR").setDataLength(65534);
        assertEquals("STRING", columns.getDataType(text));
        assertEquals("VARCHAR", text.getDataType());
        assertEquals(65534, text.getDataLength());
        assertTrue(dialect.isLob("TEXT"));
        assertTrue(dialect.isJson("JSON"));
        assertEquals(boolean.class, dialect.getJavaClassByTypeNameAndDbType("BIT#1"));
        assertEquals(byte[].class, dialect.getJavaClassByTypeNameAndDbType("BIT#8"));
        assertEquals(BigInteger.class, dialect.getJavaClassByTypeNameAndDbType("LARGEINT#39"));
    }

    /**
     * 枚举对比覆盖实体推断、驱动别名和不支持的类型，避免依赖通用 MySQL 字段枚举。
     */
    @Test
    void keepsFieldTypeCatalogsByProduct() {
        assertSame(DorisFieldType.STRING, DorisFieldType.getFromDataType("longtext"));
        assertSame(DorisFieldType.VARCHAR, DorisFieldType.getByClass(String.class));
        assertSame(StarRocksFieldType.BOOLEAN, StarRocksFieldType.getFromDataType("bool"));
        assertSame(StarRocksFieldType.DATETIME, StarRocksFieldType.getFromDataType("timestamp"));
        assertNull(DorisFieldType.getFromDataType("bigint unsigned"));
        assertNull(StarRocksFieldType.getByClass(byte[].class));
        assertSame(OpenGaussFieldType.SMALLSERIAL, OpenGaussFieldType.getByClass(short.class));
        assertSame(OpenGaussFieldType.SERIAL, OpenGaussFieldType.getFromDataType("serial"));
        assertSame(OpenGaussFieldType.BIGSERIAL, OpenGaussFieldType.getByClass(Long.class));
        assertNull(OpenGaussFieldType.getByClass(float.class));
    }

    /**
     * openGauss 保留 PostgreSQL 语法及引号，但不能根据握手版本启用 IDENTITY。
     */
    @Test
    void usesOpenGaussSequences() {
        var context = DdlTestContexts.forDialect(DbType.OPEN_GAUSS, "openGauss").setDbVersion("15.1");
        var id = new DDLFieldInfo().setName("order").setDataType("BIGINT").setFieldClass(Long.class)
                .setAutoIncrement(true).setPrimary(true);
        context.setTableName("entry").setSchema("public")
                .setDdlTableInfo(new DDLTableInfo().setTableName("entry").setFieldInfoList(List.of(id)));
        String sql = OpSelector.selectOpCreateTable(context).getCreateTableDDL();
        assertTrue(sql.contains("\"order\" BIGSERIAL"), sql);
        assertFalse(sql.contains("IDENTITY"), sql);
        assertEquals("select 1 limit 5 offset 5", context.getDialect().getPageSql("select 1", new Page<>(2, 5)));
        var orm = new RuntimeContext<>().setDbType(context.getDbType()).setSchema("public").setTableName("entry");
        assertEquals("truncate table public.entry", new TruncateSql().build(orm));
        orm.setDbType(DbType.POSTGRE_SQL.getDb());
        assertEquals("truncate table public.entry restart identity", new TruncateSql().build(orm));
    }
}
