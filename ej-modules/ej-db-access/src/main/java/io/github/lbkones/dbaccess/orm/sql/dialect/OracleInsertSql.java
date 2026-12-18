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
package io.github.lbkones.dbaccess.orm.sql.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.AccessField;
import io.github.lbkones.dbaccess.orm.sql.InsertSql;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.runner.*;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Oracle 逐行执行并按输入顺序回填生成键。使用本次 ORM 操作的连接，由外层统一归还。
 */
public class OracleInsertSql extends AbstractSqlDialect {

    /**
     * 仅在 Oracle 选择逐行写入策略且没有显式启用批处理时接管插入。
     *
     * @param context 包含方言、操作类型和写入配置的上下文
     * @return 是否由当前实现生成并执行语句
     */
    @Override
    public boolean match(RuntimeContext<?> context) {
        int oracleWriteStrategy = context.getAccessUtils().getAccessConfig().getOracleWriteStrategy();
        return context.getOperateType() == OperateType.INSERT
                && Objects.equals(context.getDbType(), DbType.ORACLE.getDb())
                && oracleWriteStrategy == 1
                && !context.isBatchIs();
    }

    /**
     * 使用与 JDBC 批处理相同的行列顺序，生成 Oracle 逐行回写写入语句。
     *
     * @param runtimeContext 当前写入上下文
     * @return 可直接交给驱动的预编译 SQL
     */
    @Override
    public String build(RuntimeContext<?> runtimeContext) {
        return InsertSql.buildRows(runtimeContext, InsertSql.Mode.JDBC_ROW);
    }

    /**
     * Oracle 按行执行普通插入，明确申请需要回填的列，逐行关闭生成键结果集。
     *
     * @param context 本次写入的 SQL、实体和值
     * @return 由运行器关闭的语句及累计写入行数
     */
    @Override
    public PsRes prepareStatementAndExe(RuntimeContext<?> context) {
        String sql = context.getSql();
        var args = context.getArgs();
        var columns = context.getAutoIncrementList();
        var names = columns.stream().map(AccessField::getColumnName).toArray(String[]::new);
        var connection = context.getConnection();
        int rows = context.getInsertRows(args);
        int width = args.size() / rows;
        var result = new PsRes();
        try {
            PreparedStatement statement = names.length == 0
                    ? connection.prepareStatement(sql) : connection.prepareStatement(sql, names);
            result.setStatement(statement);
            List<Map<String, Object>> keys = new ArrayList<>();
            int count = 0;
            for (int row = 0; row < rows; row++) {
                var values = args.subList(row * width, (row + 1) * width);
                StatementUtils.fillParams(context, statement, values);
                int affected = statement.executeUpdate();
                count += affected;
                if (names.length > 0) {
                    try (var generated = statement.getGeneratedKeys()) {
                        var records = JdbcResultUtil.readMaps(generated);
                        keys.add(records.isEmpty() ? null : records.get(0));
                    }
                }
            }
            JdbcUtils.writeBack(context.getParams(), keys, columns);
            return result.setEffectRows(count);
        } catch (SQLException error) {
            context.getAccessUtils().close(result);
            throw AccessUtils.translate("oracle insert", sql, error, context.getConfig().getDataSource());
        } catch (RuntimeException | Error error) {
            context.getAccessUtils().close(result);
            throw error;
        }
    }
}
