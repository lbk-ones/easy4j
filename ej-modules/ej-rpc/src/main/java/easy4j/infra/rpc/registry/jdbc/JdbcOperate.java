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
package easy4j.infra.rpc.registry.jdbc;

import easy4j.infra.dbaccess.orm.AccessConfig;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.dbaccess.orm.OrmFactory;
import easy4j.infra.rpc.exception.SqlRuntimeException;
import easy4j.infra.rpc.integrated.ConnectionManager;
import easy4j.infra.rpc.integrated.DefaultConnectionManager;
import easy4j.infra.rpc.integrated.IntegratedFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 为 JDBC 注册中心选择数据源并创建 ORM 实例。独立 JDBC URL 优先，否则沿用当前集成提供的数据源。
 * 同时提供连接获取和释放方法，供 ej-console 查询注册库时复用。
 */
public class JdbcOperate {
    private final ConnectionManager connectionManager;
    private IDBAccess orm;

    public JdbcOperate() {
        this(IntegratedFactory.getConfig());
    }

    public JdbcOperate(E4jRpcConfig config) {
        this(config.hasExplicitRegistryJdbcUrl()
                ? new DefaultConnectionManager(OrmFactory.getTempDataSource(config.getRegistryJdbcUrl(),
                        config.getRegistryJdbcUsername(), config.getRegistryJdbcPassword()))
                : IntegratedFactory.getConnectionManager());
    }

    public JdbcOperate(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    /**
     * 使用独立注册库简写，连接的获取和释放由原有连接管理器负责。
     *
     * @param url JDBC 连接简写，允许显式空密码
     */
    public JdbcOperate(String url) {
        this(url, null, null);
    }

    public JdbcOperate(String url, String username, String password) {
        this(new DefaultConnectionManager(OrmFactory.getTempDataSource(url, username, password)));
    }

    synchronized IDBAccess orm() {
        if (orm == null) {
            DataSource dataSource = connectionManager.getDataSource();
            AccessConfig config = new AccessConfig() {
                @Override
                public DataSource getDataSource() {
                    // The registry always uses its own datasource, including in tenant-scoped calls.
                    return dataSource;
                }
            };
            orm = OrmFactory.get(config, null, false);
        }
        return orm;
    }

    // ej-console also uses these methods to report JDBC registry records.
    public Connection getConnection() {
        try {
            return connectionManager.getConnection();
        } catch (SQLException e) {
            throw new SqlRuntimeException(e);
        }
    }

    public void releaseConnection(Connection connection) {
        connectionManager.releaseConnection(connection);
    }
}
