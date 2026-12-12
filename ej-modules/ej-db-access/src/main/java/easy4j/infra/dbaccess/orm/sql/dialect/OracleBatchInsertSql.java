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
import easy4j.infra.dbaccess.orm.runner.PsRes;
import easy4j.infra.dbaccess.orm.runner.StatementUtils;

import java.sql.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * oracle另外一种批量写入的方式，但是这种写法不会带回写
 */
public class OracleBatchInsertSql extends AbstractSqlDialect {

    @Override
    public boolean match(RuntimeContext<?> context) {
        int oracleWriteStrategy = context.getAccessUtils().getAccessConfig().getOracleWriteStrategy();
        return context.getOperateType() == OperateType.INSERT
                && Objects.equals(context.getDbType(), DbType.ORACLE.getDb())
                && oracleWriteStrategy != 1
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

        /**
         select 1, '2' from dual
         union all
         select 2, '3' from dual
         */
        sql.append(SP.SPACE);
        sql.append(SP.LEFT_BRACKET);
        Map<Integer, List<AccessField>> integerListMap = ListTs.groupBy(insertFieldsList, AccessField::getGroup);
        TreeMap<Integer, List<AccessField>> treeMap = new TreeMap<>(integerListMap);
        List<String> subSqlList = new ArrayList<>();
        for (Map.Entry<Integer, List<AccessField>> integerListEntry : treeMap.entrySet()) {
            StringBuilder subSql = new StringBuilder("select");
            subSql.append(SP.SPACE);
            List<AccessField> value = integerListEntry.getValue();
            value.sort(Comparator.comparing(AccessField::getColumnName));
            String collect = value.stream().map(e -> {
                Object columnValue = e.getColumnValue();
                boolean isNull = columnValue == null;
                if (isNull) {
                    e.setSkipPsSet(true);
                }
                String t = isNull ? "null" : e.getPlaceHolder();

                return t + " as " + e.getEscapeColumnName();
            }).collect(Collectors.joining(SP.COMMA + SP.SPACE));

            subSql.append(collect);
            subSql.append(SP.SPACE);
            subSql.append("from dual");
            subSqlList.add(subSql.toString());
        }

        String join = ListTs.join(" union all ", subSqlList);
        sql.append(SP.SPACE);
        sql.append(join);
        sql.append(SP.SPACE);
        sql.append(SP.RIGHT_BRACKET);
        return sql.toString();
    }

    @Override
    public PsRes prepareStatementAndExe(RuntimeContext<?> runtimeContext) {
        String sql = runtimeContext.getSql();
        List<Object> args = runtimeContext.getArgs();
        PsRes psRes = new PsRes();
        Connection conn = runtimeContext.getConnection();
        try {
            PreparedStatement cstmt = conn.prepareStatement(sql);
            psRes.setStatement(cstmt);
            int effectRows = 0;
            StatementUtils.fillParams(runtimeContext, cstmt, args.toArray(new Object[]{}));
            int i = cstmt.executeUpdate();
            effectRows += i;
            runtimeContext.setTempEffectRows(i);
            psRes.setEffectRows(effectRows);
        } catch (RuntimeException | Error failure) {
            runtimeContext.getAccessUtils().close(psRes);
            throw failure;
        } catch (SQLException sqlException) {
            runtimeContext.getAccessUtils().close(psRes);
            throw AccessUtils.translate("oracle ps batch", sql, sqlException, runtimeContext.getConfig().getDataSource());
        }
        return psRes;
    }
}
