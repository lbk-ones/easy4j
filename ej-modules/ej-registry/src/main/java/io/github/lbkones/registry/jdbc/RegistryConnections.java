package io.github.lbkones.registry.jdbc;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 为同一注册库提供固定的数据源和建表专用连接。
 * 普通应用只需提供数据源，已有集成可覆盖借用与归还方法以保留自己的连接管理约定。
 * 注册存储不负责关闭调用方提供的数据源。
 */
@FunctionalInterface
public interface RegistryConnections {

    /**
     * 按需解析注册库，返回值在同一客户端生命周期内应保持不变。
     *
     * @return 供 ORM 持续使用的非空注册数据源
     */
    DataSource getDataSource();

    /**
     * 取得独立的建表连接，避免修改当前业务事务的自动提交状态。
     *
     * @return 用完后必须通过当前实例归还的连接
     * @throws SQLException 建表连接不可用
     */
    default Connection getConnection() throws SQLException {
        return getDataSource().getConnection();
    }

    /**
     * 释放建表时取得的连接，集成层可覆盖连接池的归还规则。
     *
     * @param connection 从当前实例借用的非空连接
     * @throws SQLException 无法正常释放连接
     */
    default void releaseConnection(Connection connection) throws SQLException {
        connection.close();
    }
}
