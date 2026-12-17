package io.github.lbkones.pure.jdbc;

import easy4j.infra.common.enums.DbType;
import org.junit.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Locale;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * 在不安装 JDBC 驱动、不连接数据库的条件下验证协议、产品名、驱动和校验语句的映射。
 * 这里只核对连接前可见的信息，共用协议的服务端产品由 ORM 在建立连接后识别。
 */
public class SqlTypeTest {

    /**
     * 只将 ej-pure 的编译产物放入隔离加载器，避免测试进程中的 Spring、日志库或驱动
     * 掩盖意外依赖。通过反射访问隔离类，测试结束立即释放加载器持有的资源。
     *
     * @throws Exception 无法装载或执行独立的 JDBC 识别入口
     */
    @Test
    public void resolvesWithoutThirdPartyLibraries() throws Exception {
        URL location = SqlType.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader = new URLClassLoader(new URL[]{location}, ClassLoader.getPlatformClassLoader())) {
            Class<?> type = loader.loadClass(SqlType.class.getName());
            Object result = type.getMethod("resolve", String.class).invoke(null, "jdbc:h2:mem:test");
            assertEquals("org.h2.Driver", type.getMethod("driverClassName").invoke(result));
            assertEquals("select 1", type.getMethod("validationQuery").invoke(result));
            assertTrue(((Set<?>) type.getMethod("getIgnoreStateMent").invoke(null)).contains("select 1"));
            Class<?> legacy = loader.loadClass(JdbcUrlUtil.class.getName());
            assertEquals("org.sqlite.JDBC", legacy.getMethod("identifyDriver", String.class)
                    .invoke(null, "jdbc:sqlite:sample.db"));
        }
    }

    /**
     * 遍历所有具体产品，防止扩展枚举时遗漏驱动或校验语句，并核对各入口保留的标识大小写。
     */
    @Test
    public void resolvesEveryDatabaseByNameAndProtocol() {
        Set<String> ignored = SqlType.getIgnoreStateMent();
        for (DbType type : DbType.values()) {
            if (type == DbType.OTHER) {
                continue;
            }
            String name = type.getDb();
            String url = "jdbc:" + name + ":test";
            SqlType result = SqlType.resolve(url);
            assertEquals(name, type, result.dbType());
            assertFalse(name, result.driverClassName().isBlank());
            assertFalse(name, result.validationQuery().isBlank());
            assertTrue(name, ignored.contains(result.validationQuery()));
            assertEquals(name, result, SqlType.resolve("  " + name.toUpperCase(Locale.ROOT) + "  "));
            assertEquals(name, result, SqlType.resolve(url.toUpperCase(Locale.ROOT)));
            assertEquals(name, SqlType.getDataTypeByUrl(url));
            assertEquals(name, result.driverClassName(), SqlType.getDriverClassName(name));
            assertEquals(name, result.validationQuery(), SqlType.getValidateSql(name));
            assertEquals(name, result.driverClassName(), JdbcUrlUtil.identifyDriver(url));
        }
    }

    /**
     * 对照既有主库驱动和校验语句。路径、主机、用户名或密码中出现其他数据库名不能改变协议。
     */
    @Test
    public void preservesExistingDriversAndValidationQueries() {
        assertJdbc("jdbc:mysql://doris/starrocks", DbType.MYSQL, "com.mysql.cj.jdbc.Driver", "select 'x'");
        assertJdbc("jdbc:oracle:thin:@//db:1521/app@user:mysql", DbType.ORACLE,
                "oracle.jdbc.OracleDriver", "select 'x' from dual");
        assertJdbc("jdbc:sqlserver://db;databaseName=mysql", DbType.SQL_SERVER,
                "com.microsoft.sqlserver.jdbc.SQLServerDriver", "select 1");
        assertJdbc("jdbc:h2:mem:test;MODE=MySQL@sa:", DbType.H2, "org.h2.Driver", "select 1");
        assertJdbc("jdbc:postgresql://db/opengauss", DbType.POSTGRE_SQL, "org.postgresql.Driver", "select 1");
        assertJdbc("jdbc:db2://db:50000/sample", DbType.DB2,
                "com.ibm.db2.jcc.DB2Driver", "SELECT 1 FROM SYSIBM.SYSDUMMY1");
        assertJdbc("jdbc:mariadb://mysql-proxy/h2", DbType.MARIADB, "org.mariadb.jdbc.Driver", "select 1");
        assertJdbc("jdbc:sqlite:/tmp/mysql.db", DbType.SQLITE, "org.sqlite.JDBC", "select 1");
    }

    /**
     * 替换 Spring Boot 的驱动推断后仍应支持原有扩展协议，以及同一产品的不同驱动。
     */
    @Test
    public void keepsAdditionalProtocolsAndDriverAliases() {
        assertJdbc("jdbc:derby:memory:test", DbType.DERBY,
                "org.apache.derby.jdbc.EmbeddedDriver", "SELECT 1 FROM SYSIBM.SYSDUMMY1");
        assertJdbc("jdbc:hsqldb:mem:test", DbType.HSQL,
                "org.hsqldb.jdbc.JDBCDriver", "SELECT COUNT(*) FROM INFORMATION_SCHEMA.SYSTEM_USERS");
        assertJdbc("jdbc:redshift://db/test", DbType.REDSHIFT, "com.amazon.redshift.jdbc.Driver", "select 1");
        assertJdbc("jdbc:sap://db", DbType.SAP_HANA, "com.sap.db.jdbc.Driver", "SELECT 1 FROM SYS.DUMMY");
        assertJdbc("jdbc:firebirdsql://db/test", DbType.FIREBIRD,
                "org.firebirdsql.jdbc.FBDriver", "SELECT 1 FROM RDB$DATABASE");
        assertJdbc("jdbc:as400://db", DbType.DB2,
                "com.ibm.as400.access.AS400JDBCDriver", "SELECT 1 FROM SYSIBM.SYSDUMMY1");
        assertJdbc("jdbc:teradata://db", DbType.TERADATA, "com.teradata.jdbc.TeraDriver", "select 1");
        assertJdbc("jdbc:informix-sqli://db/test", DbType.INFORMIX,
                "com.informix.jdbc.IfxDriver", "select count(*) from systables");
        assertEquals(SqlType.resolve("informix"), SqlType.resolve("jdbc:informix-direct://db/test"));
        assertJdbc("jdbc:phoenix:db", DbType.PHOENIX,
                "org.apache.phoenix.jdbc.PhoenixDriver", "SELECT 1 FROM SYSTEM.CATALOG LIMIT 1");
        assertJdbc("jdbc:ch://mysql-proxy/test", DbType.CLICK_HOUSE, "com.clickhouse.jdbc.ClickHouseDriver", "select 1");
        assertJdbc("jdbc:kingbase://db/test", DbType.KINGBASE_ES, "com.kingbase.Driver", "select 1");
        assertJdbc("jdbc:kingbase8://db/test", DbType.KINGBASE_ES, "com.kingbase8.Driver", "select 1");
        assertEquals(DbType.SQL_SERVER, SqlType.resolve("Microsoft SQL Server 2022").dbType());
        assertEquals(DbType.DB2, SqlType.resolve("DB2/LINUXX8664").dbType());
        assertEquals(DbType.DORIS, SqlType.resolve("Apache Doris").dbType());
        assertEquals(DbType.MYSQL, SqlType.resolve("mysql://db/oracle").dbType());
        assertEquals(DbType.H2, SqlType.resolve("h2:mem:mysql").dbType());
        assertEquals(DbType.OTHER, SqlType.resolve("custom://mysql/oracle").dbType());
    }

    /**
     * 外层协议决定驱动，内层协议决定产品和校验语句。内层未知时仍保留包装驱动。
     */
    @Test
    public void keepsWrapperDriversDistinctFromUnderlyingProducts() {
        assertJdbc("jdbc:tc:mysql:8.0:///test", DbType.MYSQL,
                "org.testcontainers.jdbc.ContainerDatabaseDriver", "select 'x'");
        assertJdbc("jdbc:aws-wrapper:postgresql://db/test", DbType.POSTGRE_SQL,
                "software.amazon.jdbc.Driver", "select 1");
        assertJdbc("jdbc:jtds:sqlserver://db/test", DbType.SQL_SERVER,
                "net.sourceforge.jtds.jdbc.Driver", "select 1");
        assertJdbc("jdbc:jtds:sybase://db/test", DbType.SYBASE, "net.sourceforge.jtds.jdbc.Driver", "select 1");
        assertJdbc("jdbc:microsoft:sqlserver://db", DbType.SQL_SERVER,
                "com.microsoft.jdbc.sqlserver.SQLServerDriver", "select 1");
        assertJdbc("jdbc:tc:custom:1:///mysql", DbType.OTHER, "org.testcontainers.jdbc.ContainerDatabaseDriver", null);
    }

    /**
     * 对照固定预期检查统一结果及按 URL 查询的各个兼容方法。
     *
     * @param url 待识别的 JDBC 地址或连接简写
     * @param type 预期的数据库类型，包装协议的内层未知时为 OTHER
     * @param driver 预期使用的驱动类全名
     * @param query 预期的连接校验语句，内层未知时为 null
     */
    private static void assertJdbc(String url, DbType type, String driver, String query) {
        assertEquals(url, new SqlType(type, driver, query), SqlType.resolve(url));
        assertEquals(url, driver, SqlType.getDriverClassNameByUrl(url));
        assertEquals(url, query, SqlType.getValidateSqlByUrl(url));
        assertEquals(url, driver, JdbcUrlUtil.identifyDriver(url));
    }

    /**
     * 空值、残缺协议及未知协议不能根据地址中的产品名推断连接池参数。
     */
    @Test
    public void rejectsUnknownAndMalformedProtocols() {
        for (String value : new String[]{null, "  ", "jdbc:", "jdbc:mysql", "jdbc::h2:",
                "jdbc:custom://mysql-proxy/db2?mode=oracle@postgresql:h2", "jdbc:mysql-extra://db"}) {
            assertEquals(value, new SqlType(DbType.OTHER, null, null), SqlType.resolve(value));
            assertNull(value, SqlType.getDataTypeByUrl(value));
            assertNull(value, JdbcUrlUtil.identifyDriver(value));
        }
        assertNull(JdbcUrlUtil.identifyDriver("mysql"));
    }

    /**
     * 旧包继续暴露六个历史标识和 Oracle 旧版类名。修改日志过滤集合不得污染后续查询。
     */
    @Test
    public void preservesLegacyApiAndIndependentQuerySets() {
        assertArrayEquals(new String[]{"mysql", "oracle", "sqlserver", "h2", "postgresql", "db2"},
                new String[]{easy4j.infra.common.utils.SqlType.datatype1, easy4j.infra.common.utils.SqlType.datatype2,
                        easy4j.infra.common.utils.SqlType.datatype3, easy4j.infra.common.utils.SqlType.datatype4,
                        easy4j.infra.common.utils.SqlType.datatype5, easy4j.infra.common.utils.SqlType.datatype6});
        assertEquals("oracle.jdbc.driver.OracleDriver", easy4j.infra.common.utils.SqlType.getDriverClassName("oracle"));
        assertEquals("oracle.jdbc.driver.OracleDriver",
                easy4j.infra.common.utils.SqlType.getDriverClassNameByUrl("jdbc:oracle:thin:@db:1521:test"));
        Set<String> first = SqlType.getIgnoreStateMent();
        Set<String> second = easy4j.infra.common.utils.SqlType.getIgnoreStateMent();
        assertEquals(first, second);
        first.clear();
        assertTrue(second.contains("select 1"));
        second.clear();
        assertTrue(SqlType.getIgnoreStateMent().contains("select 1"));
    }
}
