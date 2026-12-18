package io.github.lbkones.dbaccess.orm.sql.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.runner.JdbcUtils;
import io.github.lbkones.dbaccess.orm.runner.PsRes;
import io.github.lbkones.dbaccess.orm.runner.StatementUtils;
import io.github.lbkones.pure.collection.ListTs;

import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

/**
 * SQLite 与 MariaDB 的普通保存需要逐行取得生成键。复用 JDBC 批处理的单行 SQL，
 * 让每个实体只接收本行实际产生的键。SPI 实例无状态，执行器借用本次 ORM 连接。
 */
public class JdbcGeneratedKeyInsertSql extends JdbcBatchInsertSql {

    /**
     * 仅处理声明了单个自增列的实体保存，批处理继续通过通用 JDBC 实现返回行数。
     *
     * @param context 已解析数据库产品、写入模式及自增列的运行上下文
     * @return 本次保存需要按行读取生成键时返回真
     */
    @Override
    public boolean match(RuntimeContext<?> context) {
        String dbType = context.getDbType();
        return context.getOperateType() == OperateType.INSERT && !context.isBatchIs()
                && (DbType.SQLITE.getDb().equals(dbType) || DbType.MARIADB.getDb().equals(dbType))
                && ListTs.isNotEmpty(context.getParams()) && ListTs.isNotEmpty(context.getAutoIncrementList())
                && context.getAutoIncrementList().size() == 1;
    }

    /**
     * 只有自增主键的实体通过显式写入 NULL 申请新键，普通实体复用标准插入模板。
     *
     * @param context 当前实体写入的非空上下文
     * @return 可逐行绑定的 INSERT 语句
     */
    @Override
    public String build(RuntimeContext<?> context) {
        if (ListTs.isEmpty(context.getInsertFields())) {
            String key = context.getAutoIncrementList().get(0).getEscapeColumnName();
            return new SQL().INSERT_INTO(context.getDotTableName()).VALUES(key, "null").toString();
        }
        return super.build(context);
    }

    /**
     * 同一条预编译语句逐行执行并及时关闭生成键结果集。多行写入借助本地事务或外层事务的
     * 保存点隔离中途失败，全部成功后才回填实体。上层运行器负责归还连接。
     *
     * @param context 本次保存的实体、事务连接和 SQL
     * @return 本次实际写入的行数
     * @throws org.springframework.dao.DataAccessException 绑定、写入或读取生成键失败时抛出
     */
    @Override
    public PsRes prepareStatementAndExe(RuntimeContext<?> context) {
        var connection = context.getConnection();
        var args = context.getArgs();
        int rows = ListTs.isEmpty(context.getInsertFields()) ? context.getParams().size() : context.getInsertRows(args);
        int width = args.size() / rows;
        String sql = context.getSql();
        String key = context.getAutoIncrementList().get(0).getColumnName();
        List<Map<String, Object>> keys = ListTs.newList();
        int count = 0;
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            boolean local = rows > 1 && connection.getAutoCommit();
            Savepoint savepoint = null;
            if (local) {
                connection.setAutoCommit(false);
            } else if (rows > 1) {
                savepoint = connection.setSavepoint();
            }
            try {
                for (int row = 0; row < rows; row++) {
                    StatementUtils.fillParams(context, statement, args.subList(row * width, (row + 1) * width));
                    count += statement.executeUpdate();
                    try (var generated = statement.getGeneratedKeys()) {
                        Object value = generated.next() ? generated.getObject(1) : null;
                        keys.add(value == null ? null : Map.of(key, value));
                    }
                }
                if (local) {
                    connection.commit();
                } else if (savepoint != null) {
                    connection.releaseSavepoint(savepoint);
                }
            } catch (SQLException | RuntimeException | Error failure) {
                /*
                 * 外层事务只回滚本次操作。本地事务仅在回滚成功后恢复自动提交，
                 * 防止恢复连接状态时隐式提交尚未撤销的行。
                 */
                try {
                    if (local) {
                        connection.rollback();
                        connection.setAutoCommit(true);
                    } else if (savepoint != null) {
                        connection.rollback(savepoint);
                        connection.releaseSavepoint(savepoint);
                    }
                } catch (SQLException recoveryFailure) {
                    failure.addSuppressed(recoveryFailure);
                }
                throw failure;
            }
            if (local) {
                connection.setAutoCommit(true);
            }
            JdbcUtils.writeBack(context.getParams(), keys, context.getAutoIncrementList());
            return new PsRes().setEffectRows(count);
        } catch (SQLException error) {
            throw AccessUtils.translate("insert", sql, error, context.getConfig().getDataSource());
        }
    }
}
