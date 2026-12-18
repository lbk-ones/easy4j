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

import io.github.lbkones.dbaccess.orm.*;
import io.github.lbkones.dbaccess.orm.runner.*;
import io.github.lbkones.dbaccess.orm.sql.DeleteSql;
import io.github.lbkones.dbaccess.orm.sql.UpdateSql;
import io.github.lbkones.pure.text.StrUtil;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * 共用主键批量修改与删除的绑定规则。每次执行固定 SET 与业务条件，仅替换最后的主键参数，
 * 避免把租户号、状态等过滤参数误认为主键。每次调用的参数和连接均保存在操作上下文中。
 */
abstract class JdbcKeyBatch extends AbstractSqlDialect {
    /**
     * 将原有过滤条件整体括起后追加主键，支持逻辑删除插件把删除转换成更新。
     *
     * @param context 带有完整主键和公共谓词的上下文
     * @return 单条可重复预编译的 SQL
     */
    @Override
    public String build(RuntimeContext<?> context) {
        var key = context.getIdList().get(0);
        String predicate = key.getEscapeColumnName() + " = ?";
        String where = context.getWhereSql();
        context.setWhereSql(StrUtil.isBlank(where) ? predicate : "(" + where + ") and " + predicate);
        return context.getOperateType() == OperateType.DELETE
                ? new DeleteSql().build(context) : new UpdateSql().build(context);
    }

    /**
     * 使用一次分配的执行器数组，批处理同步绑定参数，外部事务仍由 Spring 提交或回滚。
     *
     * @param context 本批执行上下文
     * @return 执行结果及由调用方释放的语句
     */
    @Override
    public PsRes prepareStatementAndExe(RuntimeContext<?> context) {
        var keys = context.getIdList();
        var args = new ArrayList<>(context.getArgs());
        int index = args.size();
        args.add(null);
        var executors = new Executor[keys.size()];
        var nullTypes = new HashMap<Integer, Integer>();
        int row = 0;
        for (var key : keys) {
            executors[row++] = statement -> {
                args.set(index, key.getColumnValue());
                StatementUtils.fillParams(context, statement, args, nullTypes);
            };
        }
        try {
            LogSql.exeBegin(context);
            var result = ExecutorUtil.executeBatchWithTransaction(context.getConnection(), context.getSql(),
                    executors, context.getBatchSize(), (count, affected) -> {
                        LogSql.exeEnd(context);
                        LogSql.printBath(context, context.getSql(), affected);
                        LogSql.exeBegin(context);
                    });
            context.setTempSkipPrintSql(true);
            return result;
        } catch (SQLException failure) {
            throw AccessUtils.translate("batch " + context.getOperateType(), context.getSql(),
                    failure, context.getDataSource());
        }
    }
}
