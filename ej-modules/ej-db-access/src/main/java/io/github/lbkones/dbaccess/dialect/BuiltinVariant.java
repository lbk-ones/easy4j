package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dialect.impl.DorisDialect;
import io.github.lbkones.dbaccess.dialect.impl.MysqlDialect;
import io.github.lbkones.dbaccess.dialect.impl.PostgresqlDialect;
import io.github.lbkones.dbaccess.dialect.impl.StarRocksDialect;
import io.github.lbkones.dbaccess.dll.op.api.IOpContext;
import io.github.lbkones.dbaccess.dll.op.api.OpColumnConstraints;
import io.github.lbkones.dbaccess.dll.op.api.OpDdlAlter;
import io.github.lbkones.dbaccess.dll.op.api.OpDdlIndex;
import io.github.lbkones.dbaccess.dll.op.api.OpTableConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.al.DorisOpDdlAlter;
import io.github.lbkones.dbaccess.dll.op.impl.al.StarRocksOpDdlAlter;
import io.github.lbkones.dbaccess.dll.op.impl.cc.DorisOpColumnConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.cc.MariaDBOpColumnConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.cc.OpenGaussOpColumnConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.cc.StarRocksOpColumnConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.idx.DorisOpDdlIndex;
import io.github.lbkones.dbaccess.dll.op.impl.idx.StarRocksOpDdlIndex;
import io.github.lbkones.dbaccess.dll.op.impl.tc.DorisOpTableConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.tc.StarRocksOpTableConstraints;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 内置产品使用与外部提供者相同的扩展契约。枚举保存各产品的工厂，
 * 方言与 DDL 操作逐次创建，各自持有本次操作上下文。
 */
enum BuiltinVariant implements DatabaseVariant {
    MARIADB(DbType.MARIADB, DbType.MYSQL, MysqlDialect::new, Map.of(
            OpColumnConstraints.class, MariaDBOpColumnConstraints::new)),
    DORIS(DbType.DORIS, DbType.MYSQL, DorisDialect::new, Map.of(
            OpColumnConstraints.class, DorisOpColumnConstraints::new,
            OpTableConstraints.class, DorisOpTableConstraints::new,
            OpDdlAlter.class, DorisOpDdlAlter::new,
            OpDdlIndex.class, DorisOpDdlIndex::new)),
    STARROCKS(DbType.STARROCKS, DbType.MYSQL, StarRocksDialect::new, Map.of(
            OpColumnConstraints.class, StarRocksOpColumnConstraints::new,
            OpTableConstraints.class, StarRocksOpTableConstraints::new,
            OpDdlAlter.class, StarRocksOpDdlAlter::new,
            OpDdlIndex.class, StarRocksOpDdlIndex::new)) {
        /**
         * 部分 StarRocks 版本的版本注释只包含版本号和构建编号。
         * 格式符合时使用厂商函数交叉确认。
         *
         * @param connection 由调用方管理的当前连接
         * @param version 服务端版本注释，可为空
         * @return 两种途径返回同一构建编号时确认是 StarRocks
         * @throws SQLException 驱动不支持查询时由识别入口回退
         */
        @Override
        public boolean matchesServer(Connection connection, String version) throws SQLException {
            if (version == null || !BUILD_VERSION.matcher(version).matches()) {
                return false;
            }
            try (var statement = connection.createStatement();
                 var result = statement.executeQuery("SELECT current_version()")) {
                return result != null && result.next() && version.equals(result.getString(1));
            }
        }
    },
    OPEN_GAUSS(DbType.OPEN_GAUSS, DbType.POSTGRE_SQL, PostgresqlDialect::new, Map.of(
            OpColumnConstraints.class, OpenGaussOpColumnConstraints::new));

    private static final Pattern BUILD_VERSION = Pattern.compile("\\d+\\.\\d+\\.\\d+(?:[-+].+)?");
    private final DbType product;
    private final DbType base;
    private final Function<Connection, Dialect> dialectFactory;
    private final Map<Class<? extends IOpContext>, Supplier<? extends IOpContext>> operationFactories;

    /**
     * 绑定实际产品和可复用的基础方言。
     *
     * @param product 框架对外报告的数据库类型
     * @param base 共享的基础方言
     * @param dialectFactory 根据当前连接构造产品方言
     * @param operationFactories 产品专用操作工厂，未登记的操作使用基础方言
     */
    BuiltinVariant(
            DbType product, DbType base, Function<Connection, Dialect> dialectFactory,
            Map<Class<? extends IOpContext>, Supplier<? extends IOpContext>> operationFactories) {
        this.product = product;
        this.base = base;
        this.dialectFactory = dialectFactory;
        this.operationFactories = operationFactories;
    }

    /**
     * 返回框架统一的产品标识。
     *
     * @return 实际数据库配置名
     */
    @Override
    public String dbType() {
        return product.getDb();
    }

    /**
     * 返回共享语法的来源。
     *
     * @return 对应驱动协议的基础方言
     */
    @Override
    public DbType baseType() {
        return base;
    }

    /**
     * 通过当前产品登记的工厂创建方言。
     *
     * @param connection 本次 ORM 或 DDL 所用的连接
     * @return 绑定当前连接的方言
     */
    @Override
    public Dialect createDialect(Connection connection) {
        return dialectFactory.apply(connection);
    }

    /**
     * 按实际产品选择分页规则，避免 Doris 和 StarRocks 错用 MySQL 逗号分页。
     *
     * @return 与产品方言共享的无连接分页规则
     */
    @Override
    public PageDialect pageDialect() {
        return PageDialect.of(product);
    }

    /**
     * MariaDB 与 openGauss 分别复用 MySQL 和 PostgreSQL 初始化脚本。
     *
     * @return 未找到产品脚本时可使用兼容的基础脚本则返回真
     */
    @Override
    public boolean supportsBaseScripts() {
        return this == OPEN_GAUSS || this == MARIADB;
    }

    /**
     * 仅替换各产品和基础协议存在差异的 DDL 操作，选择器负责注入上下文。
     *
     * @param operation 请求的 DDL 操作接口
     * @return 新的专用实现，空值表示复用基础规则
     */
    @Override
    public IOpContext createOperation(Class<? extends IOpContext> operation) {
        Supplier<? extends IOpContext> factory = operationFactories.get(operation);
        return factory == null ? null : factory.get();
    }
}
