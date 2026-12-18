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
package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dialect.impl.*;
import io.github.lbkones.dbaccess.helper.JdbcHelper;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

/**
 * 根据当前连接的真实产品创建 ORM 与 DDL 共用的方言。只复用识别结果，方言始终绑定调用方连接。
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class DialectFactory {

    /**
     * 获取 JDBC 标准产品名和内置变种名称的独立映射副本。
     *
     * @return 可供调用方自行修改的映射，协议伪装场景需要通过连接进一步识别
     */
    public static Properties getDefaultDatabaseTypeMappings() {
        return DatabaseVariants.productMappings();
    }

    /**
     * 识别当前连接并创建方言，变种可以覆盖基础方言的行为。
     *
     * @param connection 调用方持有的非空 JDBC 连接
     * @return 本次调用独立使用的方言
     * @throws IllegalArgumentException 未找到数据库产品对应的方言
     */
    public static Dialect get(Connection connection) {
        try {
            String dbType = JdbcHelper.getDatabaseType(connection);
            DatabaseVariant variant = DatabaseVariants.get(dbType);
            return variant == null ? create(DbType.getDbType(dbType), connection) : variant.createDialect(connection);
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("get dialect", null, e);
        }
    }

    /**
     * 按基础类型实例化方言，变种复用时仍由连接提供实际产品标识。
     *
     * @param type 已解析的基础数据库类型
     * @param connection 当前操作使用的连接
     * @return 基础方言实例
     * @throws IllegalArgumentException 未提供该类型的基础实现
     */
    static Dialect create(DbType type, Connection connection) {
        return switch (type) {
            case MYSQL -> new MysqlDialect(connection);
            case SQLITE -> new SQLiteDialect(connection);
            case POSTGRE_SQL -> new PostgresqlDialect(connection);
            case ORACLE -> new OracleDialect(connection);
            case SQL_SERVER -> new SQLServerDialect(connection);
            case H2 -> new H2Dialect(connection);
            case DB2 -> new DB2Dialect(connection);
            default -> throw new IllegalArgumentException("未找到数据库方言 " + type);
        };
    }
}
