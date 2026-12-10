package easy4j.infra.dbaccess.dll.op;

import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 管理 DDL 所需的独立连接，避免执行建表或改表时影响 Spring 业务事务的提交和回滚。
 */
public final class DdlConnections {
    /**
     * 限制该工具类被实例化。
     */
    private DdlConnections() {
    }

    /**
     * 从底层数据源直接打开连接，不经 Spring 的事务感知代理借用业务事务连接。
     *
     * @param dataSource 调用方提供的数据源，可以是事务感知代理
     * @return 由使用方负责关闭的 JDBC 连接
     * @throws SQLException 底层数据源无法建立连接
     */
    public static Connection open(DataSource dataSource) throws SQLException {
        return target(dataSource).getConnection();
    }

    /**
     * 检查连接是否绑定到当前线程中指定数据源的 Spring 事务。
     *
     * @param connection 准备执行 DDL 的候选连接
     * @param dataSource 候选连接对应的数据源，为空时视为无可检查的数据源
     * @return Spring 为该数据源绑定了此连接时返回 {@code true}
     */
    public static boolean isTransactionBound(Connection connection, DataSource dataSource) {
        return dataSource != null && DataSourceUtils.isConnectionTransactional(connection, target(dataSource));
    }

    /**
     * 逐层剥离事务感知代理，找到直接提供连接的数据源。
     *
     * @param dataSource 可能经过多层封装的数据源
     * @return 解包后的底层数据源
     */
    private static DataSource target(DataSource dataSource) {
        while (dataSource instanceof TransactionAwareDataSourceProxy proxy) {
            dataSource = proxy.getTargetDataSource();
        }
        return dataSource;
    }
}
