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
package io.github.lbkones.dbaccess;

import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.jdbc.SqlType;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import lombok.Getter;

import java.io.PrintWriter;
import java.sql.*;
import java.util.Properties;
import java.util.logging.Logger;

import javax.sql.DataSource;

/**
 * 临时的DataSource实现，每次获取连接都通过JDBC驱动直接创建新连接 目的是为了来适应db-access模块其他功能，来整合第三方数据源
 *
 * @author bokun.li
 * @date 2025-09-13
 */

public class TempDataSource implements DataSource {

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
     * 根据简写中的 JDBC 地址推断驱动，适合无需指定驱动类的独立调用。
     *
     * @param url JDBC 连接简写，不得为空
     * @throws RuntimeException 驱动无法识别或加载
     */
    public TempDataSource(String url) {
        this(ConnectionString.parse(url));
    }

    /**
     * 复用已解析的连接信息，驱动识别只读取去掉凭据的 JDBC 地址。
     *
     * @param connection 已解析的连接参数，不得为空
     * @throws RuntimeException 驱动无法识别或加载
     */
    public TempDataSource(ConnectionString connection) {
        this(SqlType.getDriverClassNameByUrl(connection.url()), connection);
    }

    /**
     * 使用连接简写初始化临时数据源，驱动加载后在每次获取连接时才访问数据库。
     *
     * @param driverClass JDBC 驱动全限定类名
     * @param url JDBC 地址或带凭据的连接简写
     * @throws RuntimeException 驱动无法加载
     */
    public TempDataSource(String driverClass, String url) {
        this(driverClass, url, null, null);
    }

    /**
     * 初始化连接属性，简写缺失的凭据沿用旧分项。调用方负责关闭取得的每个连接。
     *
     * @param driverClass JDBC 驱动全限定类名
     * @param url JDBC 地址或带凭据的连接简写
     * @param username 备用用户名，可为空
     * @param password 备用密码，可为空，允许空密码
     * @throws RuntimeException 驱动无法加载
     */
    public TempDataSource(String driverClass, String url, String username, String password) {
        this(driverClass, ConnectionString.parse(url).withDefaults(username, password));
    }

    /**
     * 装载指定驱动并创建该实例私有的连接属性，保留驱动对空密码与未设置密码的区别。
     *
     * @param driverClass JDBC 驱动全限定类名
     * @param connection 解析后的连接参数
     * @throws RuntimeException 驱动未指定、无法识别或无法加载
     */
    private TempDataSource(String driverClass, ConnectionString connection) {
        /*
         * 临时数据源必须能够直接加载驱动。未知协议在这里提示补充驱动类名，
         * 避免将空值交给反射，也避免在异常中附带地址和凭据。
         */
        CheckUtils.checkParamNotNull(driverClass, "driverClass");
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
            throw JdbcHelper.translateSqlException("getQuietConnection", null, e);
        }
    }


}
