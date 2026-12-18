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
import io.github.lbkones.dbaccess.orm.sql.InsertSql;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.runner.PsRes;
import io.github.lbkones.dbaccess.orm.runner.StatementUtils;

import java.sql.*;
import java.util.*;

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

    /**
     * 使用与 JDBC 批处理相同的行列顺序，生成 Oracle 联合查询写入语句。
     *
     * @param runtimeContext 当前写入上下文
     * @return 可直接交给驱动的预编译 SQL
     */
    @Override
    public String build(RuntimeContext<?> runtimeContext) {
        return InsertSql.buildRows(runtimeContext, InsertSql.Mode.ORACLE_UNION);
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
            StatementUtils.fillParams(runtimeContext, cstmt, args);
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
