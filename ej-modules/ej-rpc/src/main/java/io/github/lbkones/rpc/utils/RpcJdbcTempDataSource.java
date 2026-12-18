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
package io.github.lbkones.rpc.utils;

import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.rpc.exception.SqlRuntimeException;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 兼容旧的独立 RPC 数据源入口。驱动装载、凭据解析和连接创建复用数据库访问模块。
 * 每次调用获取新连接，使用完毕后由调用方归还。
 */
public class RpcJdbcTempDataSource extends TempDataSource {

    /**
     * 使用指定驱动创建临时数据源，允许在 JDBC 地址中携带连接简写。
     *
     * @param driverClass JDBC 驱动类名，不能为空
     * @param url JDBC 地址或带凭据的简写，不能为空
     * @param username 缺少简写用户名时的备用用户名，可为空
     * @param password 缺少简写密码时的备用密码，允许为空
     * @throws RuntimeException 驱动加载失败
     */
    public RpcJdbcTempDataSource(String driverClass, String url, String username, String password) {
        super(driverClass, url, username, password);
    }

    /**
     * 沿用 RPC 的非受检异常类型，保留 JDBC 异常链。
     *
     * @return 调用方负责关闭的连接
     * @throws SqlRuntimeException 创建连接失败
     */
    @Override
    public Connection getQuietConnection() {
        try {
            return getConnection();
        } catch (SQLException e) {
            throw new SqlRuntimeException(e);
        }
    }
}
