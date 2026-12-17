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
package io.github.lbkones.pure.jdbc;

import easy4j.infra.common.enums.DbType;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 根据 JDBC 协议或数据库名称一次解析产品、驱动和连接校验语句。
 * 只使用 ej-pure 和 JDK，不加载驱动、不建立连接，也不缓存带凭据的地址。
 * 内置规则在类初始化后只读，解析结果不可变，允许多个应用和线程共享。
 * 共用协议的实际服务端产品由 ORM 在取得连接后通过元数据和方言扩展识别。
 *
 * @param dbType 协议对应的数据库类型，未知时为 {@link DbType#OTHER}
 * @param driverClassName JDBC 驱动类全名，未知协议时为 null
 * @param validationQuery 连接池可使用的校验语句，无法确定下层产品时为 null
 */
public record SqlType(DbType dbType, String driverClassName, String validationQuery) {

    static final String JDBC_PREFIX = "jdbc:";
    private static final String SELECT_ONE = "select 1";
    private static final String SELECT_DUAL = "select 'x' from dual";
    private static final String SELECT_DB2 = "SELECT 1 FROM SYSIBM.SYSDUMMY1";
    private static final SqlType UNKNOWN = new SqlType(DbType.OTHER, null, null);
    private static final Map<String, SqlType> DATABASES = databases();

    /**
     * 汇总产品标识、驱动协议别名和常见 JDBC 元数据名称。共用查询语句的产品仍保留
     * 各自的类型，以便迁移目录、分页和日志等调用方按产品进行选择。
     *
     * @return 按小写名称索引的不可修改映射
     */
    private static Map<String, SqlType> databases() {
        Map<String, SqlType> index = MapUtil.newHashMap();
        register(index, DbType.MYSQL, "com.mysql.cj.jdbc.Driver", "select 'x'", "mysql+srv");
        register(index, DbType.MARIADB, "org.mariadb.jdbc.Driver", SELECT_ONE);
        register(index, DbType.ORACLE, "oracle.jdbc.OracleDriver", SELECT_DUAL);
        register(index, DbType.ORACLE_12C, "oracle.jdbc.OracleDriver", SELECT_DUAL);
        register(index, DbType.DB2, "com.ibm.db2.jcc.DB2Driver", SELECT_DB2);
        register(index, DbType.H2, "org.h2.Driver", SELECT_ONE);
        register(index, DbType.HSQL, "org.hsqldb.jdbc.JDBCDriver",
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.SYSTEM_USERS", "hsqldb", "hsql database engine");
        register(index, DbType.SQLITE, "org.sqlite.JDBC", SELECT_ONE);
        register(index, DbType.POSTGRE_SQL, "org.postgresql.Driver", SELECT_ONE, "postgres");
        register(index, DbType.SQL_SERVER2005, "com.microsoft.sqlserver.jdbc.SQLServerDriver", SELECT_ONE);
        register(index, DbType.SQL_SERVER, "com.microsoft.sqlserver.jdbc.SQLServerDriver", SELECT_ONE,
                "microsoft sql server", "sql server");
        register(index, DbType.DM, "dm.jdbc.driver.DmDriver", SELECT_ONE, "dm7", "dm8");
        register(index, DbType.XU_GU, "com.xugu.cloudjdbc.Driver", SELECT_ONE);
        register(index, DbType.KINGBASE_ES, "com.kingbase8.Driver", SELECT_ONE, "kingbase8");
        register(index, DbType.PHOENIX, "org.apache.phoenix.jdbc.PhoenixDriver",
                "SELECT 1 FROM SYSTEM.CATALOG LIMIT 1", "apache phoenix");
        register(index, DbType.GAUSS, "com.huawei.gauss.jdbc.ZenithDriver", SELECT_DUAL, "gauss");
        register(index, DbType.CLICK_HOUSE, "com.clickhouse.jdbc.ClickHouseDriver", SELECT_ONE, "ch");
        register(index, DbType.GBASE, "com.gbase.jdbc.Driver", SELECT_ONE);
        register(index, DbType.GBASEDBT, "com.gbasedbt.jdbc.Driver",
                "select count(*) from systables", "gbasedbt-sqli", "gbasedbt-direct");
        register(index, DbType.OSCAR, "com.oscar.Driver", SELECT_ONE);
        register(index, DbType.SYBASE, "com.sybase.jdbc4.jdbc.SybDriver", SELECT_ONE, "sybase ase");
        register(index, DbType.OCEAN_BASE, "com.oceanbase.jdbc.Driver", SELECT_ONE);
        register(index, DbType.FIREBIRD, "org.firebirdsql.jdbc.FBDriver",
                "SELECT 1 FROM RDB$DATABASE", "firebirdsql");
        register(index, DbType.HIGH_GO, "com.highgo.jdbc.Driver", SELECT_ONE);
        register(index, DbType.CUBRID, "cubrid.jdbc.driver.CUBRIDDriver", SELECT_ONE);
        register(index, DbType.GOLDILOCKS, "sunje.goldilocks.jdbc.GoldilocksDriver", SELECT_DUAL);
        register(index, DbType.CSIIDB, "csii.sundb.jdbc.SundbDriver", SELECT_DUAL, "sundb");
        register(index, DbType.SAP_HANA, "com.sap.db.jdbc.Driver", "SELECT 1 FROM SYS.DUMMY", "sap", "hdb");
        register(index, DbType.IMPALA, "com.cloudera.impala.jdbc41.Driver", SELECT_ONE);
        register(index, DbType.DORIS, "com.mysql.cj.jdbc.Driver", SELECT_ONE, "apache doris");
        register(index, DbType.STARROCKS, "com.starrocks.cj.jdbc.Driver", SELECT_ONE);
        register(index, DbType.OPEN_GAUSS, "org.opengauss.Driver", SELECT_ONE);
        register(index, DbType.DERBY, "org.apache.derby.jdbc.EmbeddedDriver", SELECT_DB2, "apache derby");
        register(index, DbType.REDSHIFT, "com.amazon.redshift.jdbc.Driver", SELECT_ONE);
        register(index, DbType.TERADATA, "com.teradata.jdbc.TeraDriver", SELECT_ONE);
        register(index, DbType.INFORMIX, "com.informix.jdbc.IfxDriver", "select count(*) from systables",
                "informix-sqli", "informix-direct", "informix dynamic server");

        /*
         * 同一产品可能使用不同驱动。保留原始协议选出的驱动，不能先归一成产品名再反查。
         */
        index.put("as400", new SqlType(DbType.DB2, "com.ibm.as400.access.AS400JDBCDriver", SELECT_DB2));
        index.put("kingbase", new SqlType(DbType.KINGBASE_ES, "com.kingbase.Driver", SELECT_ONE));
        return Map.copyOf(index);
    }

    /**
     * 将产品标识和协议别名指向同一份不可变结果，保留枚举标识原有的大小写。
     *
     * @param index 类初始化期间使用的可写索引
     * @param type 具体数据库类型，不包含未知类型
     * @param driver 该产品常用驱动的类全名
     * @param query 对应该产品的只读校验语句
     * @param aliases 小写协议别名或产品全名，可以省略
     */
    private static void register(Map<String, SqlType> index, DbType type, String driver,
                                 String query, String... aliases) {
        SqlType database = new SqlType(type, driver, query);
        index.put(type.getDb().toLowerCase(Locale.ROOT), database);
        for (String alias : aliases) {
            index.put(alias, database);
        }
    }

    /**
     * 解析产品名称、JDBC 地址或 Easy4j 连接简写。协议按冒号分段准确匹配，
     * 不在主机、路径、查询参数或密码中搜索产品名。普通产品名兼容旧版带版本的写法。
     *
     * @param value 可为空的数据库名称或连接地址，忽略前后空白和协议大小写
     * @return 非空的识别结果，未知时类型为 {@link DbType#OTHER}
     */
    public static SqlType resolve(String value) {
        if (StrUtil.isBlank(value)) {
            return UNKNOWN;
        }
        String input = value.strip();
        if (!StrUtil.startWithIgnoreCase(input, JDBC_PREFIX)) {
            /*
             * 兼容省略 jdbc: 的旧地址，如 mysql://host/db 和 h2:mem:demo。
             * 只截取首段，避免将地址或凭据当成数据库名称的一部分。
             */
            int separator = input.indexOf(SP.COLON);
            String name = (separator < 0 ? input : input.substring(0, separator)).toLowerCase(Locale.ROOT);
            SqlType product = DATABASES.get(name);
            if (product != null) {
                return product;
            }
            if (name.startsWith("db2/") || name.startsWith("db2 ")) {
                return DATABASES.get("db2");
            }
            if (name.startsWith("microsoft sql server ") || name.startsWith("sql server ")) {
                return DATABASES.get("sqlserver");
            }
            int end = name.indexOf(' ');
            return end > 0 ? DATABASES.getOrDefault(name.substring(0, end), UNKNOWN) : UNKNOWN;
        }

        int start = JDBC_PREFIX.length();
        int end = input.indexOf(SP.COLON, start);
        if (end <= start) {
            return UNKNOWN;
        }
        String protocol = input.substring(start, end).toLowerCase(Locale.ROOT);
        /*
         * 包装驱动由外层协议决定，内层协议只用于识别产品和校验语句。
         * 未识别的内层协议也保留可用的外层驱动，避免误选底层 JDBC 驱动。
         */
        String wrapper = switch (protocol) {
            case "tc" -> "org.testcontainers.jdbc.ContainerDatabaseDriver";
            case "aws-wrapper" -> "software.amazon.jdbc.Driver";
            case "jtds" -> "net.sourceforge.jtds.jdbc.Driver";
            case "microsoft" -> "com.microsoft.jdbc.sqlserver.SQLServerDriver";
            default -> null;
        };
        if (wrapper == null) {
            return DATABASES.getOrDefault(protocol, UNKNOWN);
        }
        int next = input.indexOf(SP.COLON, end + 1);
        SqlType nested = next > end + 1
                ? DATABASES.getOrDefault(input.substring(end + 1, next).toLowerCase(Locale.ROOT), UNKNOWN)
                : UNKNOWN;
        return new SqlType(nested.dbType, wrapper, nested.validationQuery);
    }

    /**
     * 获取与 DbType 一致的产品标识，供仍按字符串选择配置的调用方使用。
     *
     * @param url JDBC 地址、连接简写或数据库名称，可为空
     * @return 规范产品标识，无法识别时为 null
     */
    public static String getDataTypeByUrl(String url) {
        DbType type = resolve(url).dbType;
        return type == DbType.OTHER ? null : type.getDb();
    }

    /**
     * 根据原始协议选择驱动，包装地址保留外层驱动。
     *
     * @param url JDBC 地址、连接简写或数据库名称，可为空
     * @return 驱动类全名，无法识别时为 null
     */
    public static String getDriverClassNameByUrl(String url) {
        return resolve(url).driverClassName;
    }

    /**
     * 按数据库名称取得常用驱动。
     *
     * @param name 产品标识或名称，可为空
     * @return 驱动类全名，无法识别时为 null
     */
    public static String getDriverClassName(String name) {
        return resolve(name).driverClassName;
    }

    /**
     * 按地址选择连接池的验证语句，包装协议使用下层产品的语句。
     *
     * @param url JDBC 地址、连接简写或数据库名称，可为空
     * @return 验证语句，无法识别时为 null
     */
    public static String getValidateSqlByUrl(String url) {
        return resolve(url).validationQuery;
    }

    /**
     * 按数据库名称获取连接池的验证语句。
     *
     * @param name 产品标识或名称，可为空
     * @return 验证语句，无法识别时为 null
     */
    public static String getValidateSql(String name) {
        return resolve(name).validationQuery;
    }

    /**
     * 提供日志和链路跟踪需要忽略的连接校验语句。调用方可以独立补充或删除条目。
     *
     * @return 去重后的可修改副本，修改不影响后续查询
     */
    public static Set<String> getIgnoreStateMent() {
        Set<String> queries = SetUtil.newHashSet();
        for (SqlType database : DATABASES.values()) {
            queries.add(database.validationQuery);
        }
        return queries;
    }
}
