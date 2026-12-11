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
package easy4j.infra.dbaccess.dialect;

import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.dbaccess.dialect.impl.*;
import easy4j.infra.dbaccess.helper.JdbcHelper;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Properties;

/**
 * 获取方言的入口
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class DialectFactory {

    private static final Properties databaseTypeMappings = getDefaultDatabaseTypeMappings();

    public static Properties getDefaultDatabaseTypeMappings() {
        Properties databaseTypeMappings = new Properties();
        databaseTypeMappings.setProperty("H2", DbType.H2.getDb());
        databaseTypeMappings.setProperty("MySQL", DbType.MYSQL.getDb());
        databaseTypeMappings.setProperty("Oracle", DbType.ORACLE.getDb());
        databaseTypeMappings.setProperty("PostgreSQL", DbType.POSTGRE_SQL.getDb());
        databaseTypeMappings.setProperty("Microsoft SQL Server", DbType.SQL_SERVER.getDb());
        databaseTypeMappings.setProperty("DB2", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/NT", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/NT64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2 UDP", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUX", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUX390", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUXX8664", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/LINUXZ64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/400 SQL", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/6000", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2 UDB iSeries", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/AIX64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/HPUX", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/HP64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/SUN", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/SUN64", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/PTX", DbType.DB2.getDb());
        databaseTypeMappings.setProperty("DB2/2", DbType.DB2.getDb());
        return databaseTypeMappings;
    }


    public static Dialect get(Connection connection) {
        Dialect resDialect = null;
        String dbType = null;
        try {
            DatabaseMetaData databaseMetaData = connection.getMetaData();
            String databaseProductName = databaseMetaData.getDatabaseProductName();
            dbType = databaseTypeMappings.getProperty(databaseProductName);
            if (StrUtil.isEmpty(dbType)) {
                throw new IllegalArgumentException("the dbType is empty " + dbType);
            }
            if (DbType.MYSQL.getDb().equals(dbType)) {
                resDialect = new MysqlDialect(connection);
            } else if (DbType.POSTGRE_SQL.getDb().equals(dbType)) {
                resDialect = new PostgresqlDialect(connection);
            } else if (DbType.ORACLE.getDb().equals(dbType)) {
                resDialect = new OracleDialect(connection);
            } else if (DbType.SQL_SERVER.getDb().equals(dbType)) {
                resDialect = new SQLServerDialect(connection);
            } else if (DbType.H2.getDb().equals(dbType)) {
                resDialect = new H2Dialect(connection);
            } else if (DbType.DB2.getDb().equals(dbType)) {
                resDialect = new DB2Dialect(connection);
            }
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("get dialect", null, e);
        }
        if (resDialect == null) {
            throw new IllegalArgumentException("not find the db dialect: " + dbType);
        }
        return resDialect;
    }

}
