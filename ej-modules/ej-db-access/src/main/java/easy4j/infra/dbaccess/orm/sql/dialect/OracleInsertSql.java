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
package easy4j.infra.dbaccess.orm.sql.dialect;

import easy4j.infra.common.enums.DbType;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.orm.AccessField;
import easy4j.infra.dbaccess.orm.AccessUtils;
import easy4j.infra.dbaccess.orm.OperateType;
import easy4j.infra.dbaccess.orm.RuntimeContext;
import easy4j.infra.dbaccess.orm.runner.*;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * oracle 单条循环写入，带回写
 */
public class OracleInsertSql extends AbstractSqlDialect {

    @Override
    public boolean match(RuntimeContext<?> context) {
        int oracleWriteStrategy = context.getAccessUtils().getAccessConfig().getOracleWriteStrategy();
        return context.getOperateType() == OperateType.INSERT
                && Objects.equals(context.getDbType(), DbType.ORACLE.getDb())
                && oracleWriteStrategy == 1
                && !context.isBatchIs();
    }

    @Override
    public String build(RuntimeContext<?> runtimeContext) {
        String dotTableName = runtimeContext.getDotTableName();
        StringBuilder sql = new StringBuilder("insert into " + dotTableName + SP.SPACE);
        List<AccessField> insertFieldsList = runtimeContext.getInsertFields();
        List<AccessField> insertFields = runtimeContext.getColumnInfoList(insertFieldsList);
        List<String> fields = new ArrayList<>();
        for (AccessField insertField : insertFields) {
            String escapeColumnName = insertField.getEscapeColumnName();
            fields.add(escapeColumnName);
        }
        if (!fields.isEmpty()) {
            sql.append("(").append(ListTs.join(SP.SPACE + SP.COMMA + SP.SPACE, fields)).append(")");
        }
        sql.append(SP.SPACE);
        sql.append("values");
        sql.append(SP.SPACE);
        sql.append(SP.LEFT_BRACKET);
        for (int i = 0; i < insertFields.size(); i++) {
            AccessField accessField = insertFields.get(i);
            sql.append(SP.SPACE);
            if (i != 0) {
                sql.append(SP.COMMA);
            }
            sql.append(accessField.getPlaceHolder());
        }
        sql.append(SP.RIGHT_BRACKET);
        return sql.toString();
    }

    /**
     * oracle的批量写入很特殊，特别是要回写就更特殊了，所以只有这样将就一下
     *
     * @param runtimeContext the function argument
     * @return
     */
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
                StatementUtils.fillParams(context, statement, values.toArray());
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
