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
package easy4j.infra.rpc.integrated;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.JdbcUrlUtil;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.exception.RpcException;
import easy4j.infra.rpc.utils.RpcJdbcTempDataSource;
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
            String s = JdbcUrlUtil.identifyDriver(registryJdbcUrl);
            if (s == null) {
                throw new RpcException("not identify driver :" + registryJdbcUrl);
            }
            dataSource = new RpcJdbcTempDataSource(s, registryJdbcUrl, registryJdbcUsername, registryJdbcPassword);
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
