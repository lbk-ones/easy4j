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
package io.github.lbkones.registry.jdbc;

import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

/**
 * 解析独立注册库或复用宿主提供的连接管理器。建表和控制台查询都经同一实例借还连接。
 * 数据源由提供者管理，注册客户端关闭时仅归还借用的连接。
 */
public class JdbcOperate implements RegistryConnections {
    private final RegistryConnections connections;

    /**
     * 未指定独立注册库时沿用宿主连接的借还规则，独立地址优先使用自己的凭据。
     *
     * @param config 非空注册配置
     * @param fallback 宿主提供的连接管理器，已配置独立地址时允许为空
     * @throws RegistryException 未配置地址且宿主未提供连接
     */
    public JdbcOperate(RegistryConfig config, RegistryConnections fallback) {
        if (config.hasExplicitRegistryJdbcUrl()) {
            DataSource source = OrmFactory.getTempDataSource(
                    config.getRegistryJdbcUrl(),
                    config.getRegistryJdbcUsername(),
                    config.getRegistryJdbcPassword());
            connections = () -> source;
        } else if (fallback != null) {
            connections = fallback;
        } else {
            throw new RegistryException("请提供注册库 JDBC 地址或连接管理器");
        }
    }

    /**
     * 包装外部连接管理器，避免丢失容器原有的归还语义。
     *
     * @param connections 外部连接管理器，非空
     */
    public JdbcOperate(RegistryConnections connections) {
        this.connections = Objects.requireNonNull(connections, "connections");
    }

    /**
     * 连接独立注册库，允许在地址末尾提供用户名和空密码。
     *
     * @param url 非空 JDBC 地址或带凭据的简写
     */
    public JdbcOperate(String url) {
        this(url, null, null);
    }

    /**
     * 以分项凭据补全独立注册库连接。
     *
     * @param url JDBC 连接地址，可包含凭据简写
     * @param username 简写未提供用户名时的默认值，允许为空
     * @param password 简写未提供密码时的默认值，允许为空
     */
    public JdbcOperate(String url, String username, String password) {
        DataSource source = OrmFactory.getTempDataSource(url, username, password);
        connections = () -> source;
    }

    /**
     * 解析供注册存储使用的数据源。
     *
     * @return 注册库的数据源
     */
    @Override
    public DataSource getDataSource() {
        return connections.getDataSource();
    }

    /**
     * 为注册表初始化或控制台查询借用连接。
     *
     * @return 由调用者通过本适配器归还的注册库连接
     * @throws RegistryException 借用连接失败
     */
    @Override
    public Connection getConnection() {
        try {
            return connections.getConnection();
        } catch (SQLException e) {
            throw new RegistryException("无法取得注册库连接", e);
        }
    }

    /**
     * 将借用的连接交还原管理器。
     *
     * @param connection 查询结束后待释放的连接
     * @throws RegistryException 归还连接失败
     */
    @Override
    public void releaseConnection(Connection connection) {
        try {
            connections.releaseConnection(connection);
        } catch (SQLException e) {
            throw new RegistryException("无法归还注册库连接", e);
        }
    }
}
