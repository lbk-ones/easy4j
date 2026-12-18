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
package io.github.lbkones.rpc.integrated;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.SqlType;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.utils.RpcJdbcTempDataSource;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 没有则数据源降级使用这个
 *
 * @author bokun
 * @since 2.0.1
 */
@Slf4j
public class DefaultConnectionManager implements ConnectionManager {

    public static final DefaultConnectionManager INSTANCE = new DefaultConnectionManager();

    DataSource dataSource;

    public DefaultConnectionManager() {
    }

    public DefaultConnectionManager(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 优先复用外部数据源，独立注册库按其 JDBC 协议确定驱动并在首次访问时创建临时数据源。
     *
     * @return 当前管理器共享的数据源，借用的连接由调用方归还
     * @throws RpcException 未配置注册库地址或无法识别其驱动
     */
    @Override
    public synchronized DataSource getDataSource() {
        if (dataSource == null) {
            E4jRpcConfig rpcConfig = IntegratedFactory.getConfig();
            String registryJdbcUrl = rpcConfig.getRegistryJdbcUrl();
            String registryJdbcUsername = rpcConfig.getRegistryJdbcUsername();
            String registryJdbcPassword = rpcConfig.getRegistryJdbcPassword();
            if (StrUtil.isBlank(registryJdbcUrl)) {
                throw new RpcException("RPC not loaded yet, please switch scenarios to call");
            }
            String driver = SqlType.getDriverClassNameByUrl(registryJdbcUrl);
            if (driver == null) {
                throw new RpcException("无法识别 RPC 注册库的 JDBC 驱动，请检查 registry-jdbc-url");
            }
            dataSource = new RpcJdbcTempDataSource(driver, registryJdbcUrl, registryJdbcUsername, registryJdbcPassword);
        }
        return dataSource;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return getDataSource().getConnection();
    }

    @Override
    public void releaseConnection(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {

            }
        }
    }
}
