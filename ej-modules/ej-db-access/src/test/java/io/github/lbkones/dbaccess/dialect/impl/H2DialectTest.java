package io.github.lbkones.dbaccess.dialect.impl;

import com.alibaba.druid.pool.DruidDataSource;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 复现调度执行历史在 H2 和 Druid 防火墙下分页失败的问题。
 * 每个场景独占内存库，查询通过 ORM 执行，连接池由当前用例关闭。
 */
class H2DialectTest {
    private static final String QUERY =
            "select X as SHARD_INDEX from SYSTEM_RANGE(0, 4) where X > ? order by X desc";

    /**
     * 使用示例工程的防火墙和历史库的事务代理，验证首、次页均能保留排序和绑定参数。
     *
     * @throws SQLException 配置连接池或获取测试连接失败
     */
    @Test
    void paginatesHistoryThroughDruidWall() throws SQLException {
        try (var pool = new DruidDataSource()) {
            pool.setUrl("jdbc:h2:mem:history_wall");
            pool.setValidationQuery("select 1");
            pool.setFilters("wall");
            assertPages(new TransactionAwareDataSourceProxy(pool), true);
        }
    }

    /**
     * 在 H2 禁用 LIMIT 的模式下执行原有标准分页 SQL，防止为适配连接池破坏兼容模式。
     *
     * @param mode 当前测试使用的兼容模式
     * @throws SQLException 获取测试连接失败
     */
    @ParameterizedTest
    @ValueSource(strings = {"Oracle", "MSSQLServer", "STRICT"})
    void preservesStandardPagingInModesWithoutLimit(String mode) throws SQLException {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:history_" + mode + ";MODE=" + mode);
        assertPages(source, false);
    }

    /**
     * 仅生成 SQL 且没有借用连接时继续使用标准语法，深页偏移按长整型计算。
     */
    @Test
    void rendersStandardPagingWithoutConnection() {
        assertEquals(QUERY + " offset 4294967292 rows fetch next 2 rows only",
                new H2Dialect(null).getPageSql(QUERY, new Page<>(Integer.MAX_VALUE, 2)));
    }

    /**
     * 使用与控制台一致的方言入口生成分页 SQL，归还连接后再由 ORM 取数。
     *
     * @param source 当前场景的数据源，调用方负责释放连接池
     * @param supportsLimit 当前连接的 H2 模式是否支持 LIMIT
     * @throws SQLException 无法借用或归还测试连接
     */
    private void assertPages(DataSource source, boolean supportsLimit) throws SQLException {
        String first;
        String second;
        try (var connection = source.getConnection()) {
            var dialect = new H2Dialect(connection);
            first = dialect.getPageSql(QUERY, new Page<>(1, 2));
            second = dialect.getPageSql(QUERY, new Page<>(2, 2));
        }
        assertEquals(QUERY + (supportsLimit ? " limit 2 offset 2" : " offset 2 rows fetch next 2 rows only"), second);
        var orm = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        assertEquals(List.of(Map.of("SHARD_INDEX", 4L), Map.of("SHARD_INDEX", 3L)),
                orm.queryMapListBySql(first, false, 0));
        assertEquals(List.of(Map.of("SHARD_INDEX", 2L), Map.of("SHARD_INDEX", 1L)),
                orm.queryMapListBySql(second, false, 0));
    }
}
