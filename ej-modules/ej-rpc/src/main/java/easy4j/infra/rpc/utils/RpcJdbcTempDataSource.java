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
package easy4j.infra.rpc.utils;

import io.github.lbkones.pure.net.ConnectionString;
import easy4j.infra.rpc.exception.SqlRuntimeException;
import lombok.Getter;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * 临时的DataSource实现，每次获取连接都通过JDBC驱动直接创建新连接
 *
 * @author bokun.li
 * @date 2025-09-13
 */

public class RpcJdbcTempDataSource implements DataSource {

    @Getter
    private final String driverClass;
    @Getter
    private final String url;
    @Getter
    private final String username;
    @Getter
    private final String password;
    private final Properties connectionProperties;

    private PrintWriter logWriter;
    private int loginTimeout;

    /**
     * 初始化独立 RPC JDBC 数据源。创建时加载驱动，实际获取连接时使用解析后的地址和凭据。
     *
     * @param driverClass JDBC 驱动类名
     * @param url JDBC 地址或连接简写
     * @param username 备用用户名，可为空
     * @param password 备用密码，可为空
     * @throws RuntimeException 无法加载驱动
     */
    public RpcJdbcTempDataSource(String driverClass, String url, String username, String password) {
        ConnectionString connection = ConnectionString.parse(url).withDefaults(username, password);
        this.driverClass = driverClass;
        this.url = connection.url();
        this.username = connection.username();
        this.password = connection.password();

        try {
            Class.forName(driverClass);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException(e);
        }

        this.connectionProperties = new Properties();
        if (this.username != null) {
            this.connectionProperties.setProperty("user", this.username);
        }
        if (this.password != null) {
            this.connectionProperties.setProperty("password", this.password);
        }

        this.logWriter = null;
        this.loginTimeout = 0;
    }

    /**
     * 获取数据库连接
     * 每次调用都会通过JDBC驱动创建新的连接
     */
    @Override
    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(url, connectionProperties);
    }

    /**
     * 使用指定的用户名和密码获取连接
     */
    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        Properties props = new Properties();
        props.setProperty("user", username);
        props.setProperty("password", password);
        return DriverManager.getConnection(url, props);
    }

    /**
     * 获取日志输出流
     */
    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return logWriter;
    }

    /**
     * 设置日志输出流
     */
    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        this.logWriter = out;
    }

    /**
     * 设置登录超时时间（秒）
     */
    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        this.loginTimeout = seconds;
        DriverManager.setLoginTimeout(seconds);
    }

    /**
     * 获取登录超时时间
     */
    @Override
    public int getLoginTimeout() throws SQLException {
        return loginTimeout;
    }

    /**
     * 获取父日志记录器
     */
    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException("getParentLogger is not supported");
    }

    /**
     * 类型转换方法
     */
    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) {
            return (T) this;
        }
        throw new SQLException("DataSource does not support unwrapping to " + iface.getName());
    }

    /**
     * 检查是否可以转换为指定类型
     */
    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return iface.isInstance(this);
    }

    /**
     * 安静的获取连接 不申明异常
     *
     * @return Connection
     */
    public Connection getQuietConnection() {
        try {
            return getConnection();
        } catch (SQLException e) {
            throw new SqlRuntimeException(e);
        }
    }


}
