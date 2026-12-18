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

import io.github.lbkones.registry.jdbc.RegistryConnections;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * RPC 宿主提供的连接管理器，同时遵守共享注册存储的连接借用和归还约定。
 *
 * @author bokun
 * @since 2.0.1
 */
public interface ConnectionManager extends RegistryConnections {

    /**
     * 解析宿主提供的数据源，在注册存储的生命周期中保持相同实例。
     *
     * @return 注册数据源
     */
    @Override
    DataSource getDataSource();

    /**
     * 从当前数据源借用初始化或查询连接。
     *
     * @return 需归还的连接
     * @throws SQLException 数据库连接失败
     */
    @Override
    Connection getConnection() throws SQLException;

    /**
     * 通过原宿主的连接管理规则归还连接。
     *
     * @param connection 已借用的连接
     */
    @Override
    void releaseConnection(Connection connection);


}
