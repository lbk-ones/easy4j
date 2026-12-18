package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.op.api.IOpContext;
import io.github.lbkones.pure.text.StrUtil;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 描述共享 JDBC 协议的数据库产品。通过 META-INF/services 注册实现，DDL 和 ORM 共用识别结果。
 * 提供者会被多个线程复用，只保存不可变的匹配规则，不能保留连接或操作上下文。
 */
public interface DatabaseVariant {

    /**
     * 提供与其他产品不重复的标识。应用扩展可以使用自定义名称，无需修改 DbType。
     *
     * @return 非空的小写产品标识，同时用于运行上下文和初始化脚本文件名
     */
    String dbType();

    /**
     * 指定未覆盖的 SQL、标识符及元数据处理规则所使用的基础方言。
     *
     * @return 当前支持共享协议探测的基础类型为 MySQL 和 PostgreSQL
     */
    DbType baseType();

    /**
     * 判断单项 JDBC 产品名、版本、驱动名或服务端版本信息是否明确标识本产品。
     * 只有协议相符才检查版本等补充信息，默认忽略大小写匹配产品标识。
     *
     * @param signature 非空的单项识别信息
     * @return 能确定产品时返回真
     */
    default boolean matches(String signature) {
        return StrUtil.containsIgnoreCase(signature, dbType());
    }

    /**
     * 当服务端版本信息仍缺少产品名时，允许同协议的变种进行只读确认。
     * 提供者须自行关闭语句和结果集，不能改变事务状态或关闭连接。
     *
     * @param connection 当前连接，调用方负责释放
     * @param version 服务端返回的版本注释或版本函数结果，可为空
     * @return 确认为本产品时返回真，默认不做额外查询
     * @throws SQLException 探测失败时继续检查同协议的其他提供者，均未命中则沿用基础方言
     */
    default boolean matchesServer(Connection connection, String version) throws SQLException {
        return false;
    }

    /**
     * 为本次访问创建方言。默认沿用基础方言的分页、类型映射和转义规则。
     *
     * @param connection 调用方持有的当前连接，由调用方归还
     * @return 与当前连接绑定的独立方言
     */
    default Dialect createDialect(Connection connection) {
        return DialectFactory.create(baseType(), connection);
    }

    /**
     * 提供离线生成 SQL 时的分页规则。与基础方言语法不一致的变种可单独覆盖，
     * 返回的规则不能依赖 JDBC 连接或保存本次查询状态。
     *
     * @return 可跨线程复用的分页方言，默认沿用基础产品的规则
     */
    default PageDialect pageDialect() {
        return PageDialect.of(baseType());
    }

    /**
     * 决定缺少产品专用初始化脚本时是否允许复用基础方言的脚本。
     * 默认禁用，防止将基础库的引擎或关系约束直接发给不支持它们的数据库。
     *
     * @return 已确认基础脚本兼容时返回真
     */
    default boolean supportsBaseScripts() {
        return false;
    }

    /**
     * 按 DDL 操作接口提供专用实现。选择器负责绑定本次上下文，多个操作之间不能共用实例。
     *
     * @param operation 列、表约束、建表、索引、变更或 SQL 执行接口
     * @return 实现指定接口的新对象，返回空值时沿用基础方言
     */
    default IOpContext createOperation(Class<? extends IOpContext> operation) {
        return null;
    }
}
