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

import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.sql.InsertSql;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.runner.*;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/**
 * <pre>
 * jdbc batch insert 模式
 * oracle 正常来说不会进入这个规则 oracle {@link OracleBatchInsertSql} {@link OracleInsertSql}
 * 但是如果oracle调用 batchSave也是会进入这个规则的
 * ps: jdbc的batch模式是不会代入回写的
 * </pre>
 */
@Slf4j
public class JdbcBatchInsertSql extends AbstractSqlDialect {

    @Override
    public boolean match(RuntimeContext<?> context) {
        OperateType operateType = context.getOperateType();
        return operateType == OperateType.INSERT && context.isBatchIs();
    }

    /**
     * 生成可重复绑定的单行插入语句，供批处理和逐行读取生成键的实现复用。
     *
     * @param runtimeContext 已解析实体列与参数占位符的上下文
     * @return 按绑定顺序排列的单行插入语句
     */
    @Override
    public String build(RuntimeContext<?> runtimeContext) {
        return InsertSql.buildRows(runtimeContext, InsertSql.Mode.JDBC_ROW);
    }

    @Override
    public PsRes prepareStatementAndExe(RuntimeContext<?> runtimeContext) {
        String sql = runtimeContext.getSql();
        int batchSize = runtimeContext.getBatchSize();
        List<Object> args = runtimeContext.getArgs();
        PsRes psRes;
        int insertRows = runtimeContext.getInsertRows(args);
        /*
         * 行宽由列模板确定。直接按区间绑定，避免逐行扩容数组和复制所有分片。
         */
        int width = args.size() / insertRows;
        Connection conn = runtimeContext.getConnection();
        try {
            /*
             * 同一预编译语句各批次共用参数元数据，避免每个空值都向驱动查询一次列类型。
             */
            Map<Integer, Integer> nullTypes = new HashMap<>();
            Executor[] executors = new Executor[insertRows];
            LogSql.exeBegin(runtimeContext);
            for (int i = 0; i < insertRows; i++) {
                int offset = i * width;
                executors[i] = pstmt -> StatementUtils.fillParams(runtimeContext, pstmt,
                        args.subList(offset, offset + width), nullTypes);
            }
            psRes = ExecutorUtil.executeBatchWithTransaction(conn, sql, executors, batchSize, (count, batchEffectRows) -> {
                LogSql.exeEnd(runtimeContext);
                LogSql.printBath(runtimeContext, sql, batchEffectRows);
                if (count < insertRows && count > 0) {
                    // 说明还有剩下的要执行 所以要为下一次的执行初始化开始时间
                    LogSql.exeBegin(runtimeContext);
                }
            });
        } catch (SQLException e) {
            throw AccessUtils.translate("batch insert", sql, e, runtimeContext.getConfig().getDataSource());
        }
        runtimeContext.setTempSkipPrintSql(true);
        return psRes;
    }
}
