/*
 * Copyright (c) 2011-2022, baomidou (jobob@qq.com).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.pure.jdbc;

/**
 * 定义 JDBC 和分页方言识别使用的数据库类型。
 * 类型标识和描述随枚举常量固定，保留原枚举类型以供方言选择和调用方比较。
 *
 * @author hubin
 * @since 2018-06-23
 */
public enum DbType {

    /**
     * MYSQL
     */
    MYSQL("mysql", "MySql数据库"),
    /**
     * MARIADB
     */
    MARIADB("mariadb", "MariaDB数据库"),
    /**
     * ORACLE
     */
    ORACLE("oracle", "Oracle11g及以下数据库(高版本推荐使用ORACLE_NEW)"),
    /**
     * Oracle 12c 及以上版本的分页方言。
     */
    ORACLE_12C("oracle12c", "Oracle12c+数据库"),
    /**
     * DB2
     */
    DB2("db2", "DB2数据库"),
    /**
     * H2
     */
    H2("h2", "H2数据库"),
    /**
     * HSQL
     */
    HSQL("hsql", "HSQL数据库"),
    /**
     * SQLITE
     */
    SQLITE("sqlite", "SQLite数据库"),
    /**
     * POSTGRE
     */
    POSTGRE_SQL("postgresql", "Postgre数据库"),
    /**
     * SQLSERVER2005
     */
    SQL_SERVER2005("sqlserver2005", "SQLServer2005数据库"),
    /**
     * SQLSERVER
     */
    SQL_SERVER("sqlserver", "SQLServer数据库"),
    /**
     * DM
     */
    DM("dm", "达梦数据库"),
    /**
     * xugu
     */
    XU_GU("xugu", "虚谷数据库"),
    /**
     * Kingbase
     */
    KINGBASE_ES("kingbasees", "人大金仓数据库"),
    /**
     * Phoenix
     */
    PHOENIX("phoenix", "Phoenix HBase数据库"),
    /**
     * Gauss
     */
    GAUSS("zenith", "Gauss 数据库"),
    /**
     * ClickHouse
     */
    CLICK_HOUSE("clickhouse", "clickhouse 数据库"),
    /**
     * GBase
     */
    GBASE("gbase", "南大通用(华库)数据库"),
    GBASEDBT("gbasedbt", "南大通用数据库"),
    /**
     * Oscar
     */
    OSCAR("oscar", "神通数据库"),
    /**
     * Sybase
     */
    SYBASE("sybase", "Sybase ASE 数据库"),
    /**
     * OceanBase
     */
    OCEAN_BASE("oceanbase", "OceanBase 数据库"),
    /**
     * Firebird
     */
    FIREBIRD("Firebird", "Firebird 数据库"),

    /**
     * HighGo
     */
    HIGH_GO("highgo", "瀚高数据库"),
    /**
     * CUBRID
     */
    CUBRID("cubrid", "CUBRID数据库"),

    /**
     * GOLDILOCKS
     */
    GOLDILOCKS("goldilocks", "GOLDILOCKS数据库"),
    /**
     * 科蓝数据库。
     */
    CSIIDB("csiidb", "CSIIDB数据库"),
    /**
     * SAP HANA 数据库。
     */
    SAP_HANA("hana", "SAP_HANA数据库"),
    /**
     * Impala
     */
    IMPALA("impala", "impala数据库"),
    /**
     * 未识别的数据库或无确定下层产品的 JDBC 包装协议。
     */
    OTHER("other", "其他数据库"),
    /**
     * 使用 MySQL 协议的 Apache Doris。
     */
    DORIS("doris", "Apache Doris 数据库"),
    /**
     * 使用 MySQL 协议的 StarRocks。
     */
    STARROCKS("starrocks", "StarRocks 数据库"),
    /**
     * 使用 PostgreSQL 协议的 openGauss，与使用 zenith 标识的 GAUSS 分开识别。
     */
    OPEN_GAUSS("opengauss", "openGauss 数据库"),
    /**
     * 以下产品保留原 JDBC 驱动识别范围，具体 ORM 和建表能力由方言模块提供。
     */
    DERBY("derby", "Apache Derby 数据库"),
    REDSHIFT("redshift", "Amazon Redshift 数据库"),
    TERADATA("teradata", "Teradata 数据库"),
    INFORMIX("informix", "Informix 数据库");

    /**
     * 数据库名称
     */
    private final String db;
    /**
     * 描述
     */
    private final String desc;

    /**
     * 初始化数据库类型的标识与描述。
     *
     * @param db   不区分大小写使用的数据库标识
     * @param desc 供日志或界面展示的数据库描述
     */
    DbType(String db, String desc) {
        this.db = db;
        this.desc = desc;
    }

    /**
     * 返回数据库类型的配置和匹配标识。
     *
     * @return 枚举声明中的数据库标识
     */
    public String getDb() {
        return db;
    }

    /**
     * 返回数据库类型的展示描述。
     *
     * @return 枚举声明中的数据库描述
     */
    public String getDesc() {
        return desc;
    }

    /**
     * 按数据库标识忽略大小写查找类型。
     *
     * @param dbType 待匹配的数据库标识，可为空
     * @return 匹配到的类型，缺失或未识别时返回 OTHER
     */
    public static DbType getDbType(String dbType) {
        for (DbType type : DbType.values()) {
            if (type.db.equalsIgnoreCase(dbType)) {
                return type;
            }
        }
        return OTHER;
    }
}
