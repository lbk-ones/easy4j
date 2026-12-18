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
package io.github.lbkones.dbaccess.orm.runner;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.orm.*;
import lombok.Getter;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.lang.reflect.Field;
import java.sql.*;
import java.util.*;
import java.util.function.Function;

/**
 * 以外层提供的连接执行预编译语句。优先使用方言执行器，普通路径仅按实体声明回填生成键。
 * 连接生命周期由访问上下文管理，成功的语句交给运行器在消费结果后关闭。
 */
@Getter
public class JdbcUtils {

    public static final List<String> KEY_NAME = ListTs.asList("GENERATED_KEYS", "GENERATED_KEY");

    private final Connection connection;

    /**
     * 绑定本次操作复用的连接。
     *
     * @param connection 已由外层借出的连接
     */
    public JdbcUtils(Connection connection) {
        this.connection = connection;
    }

    /**
     * 尝试委托方言专用的执行逻辑。
     *
     * @param context 当前语句上下文
     * @return 方言执行结果，未匹配时为空
     */
    PsRes psOperateFunc(RuntimeContext<?> context) {
        Function<RuntimeContext<?>, PsRes> psOperateFunction = context.getPsOperateFunction();
        if (psOperateFunction != null) {
            return psOperateFunction.apply(context);
        }
        return null;
    }

    /**
     * 执行普通写操作。仅实体声明了自增列时申请生成键，避免驱动返回无用的整行或 ROWID。
     *
     * @param context 当前写操作，方言执行器优先处理
     * @return 成功时由调用方回收的语句和影响行数
     */
    public PsRes update(RuntimeContext<?> context) {
        PsRes result = psOperateFunc(context);
        if (result != null) return result;
        String sql = context.getSql();
        var columns = context.getAutoIncrementList();
        boolean keys = context.getOperateType() == OperateType.INSERT
                && !ListTs.isEmpty(columns) && !ListTs.isEmpty(context.getParams())
                && (context.getDialect() == null || context.getDialect().supportsGeneratedKeys());
        try {
            result = ExecutorUtil.executeUpdate(connection, sql, new Executor() {
                /**
                 * 按 SQL 占位符顺序绑定当前操作的参数。
                 *
                 * @param statement 当前写语句
                 * @throws SQLException 驱动绑定失败
                 */
                @Override
                public void setParameters(PreparedStatement statement) throws SQLException {
                    StatementUtils.fillParams(context, statement, context.getArgs());
                }
            }, keys ? Statement.RETURN_GENERATED_KEYS : null);
            if (keys) {
                try (ResultSet generated = result.getStatement().getGeneratedKeys()) {
                    if (generated != null) {
                        var rows = JdbcResultUtil.readMaps(generated);
                        writeBack(context.getParams(), rows, columns);
                        if (result.getEffectRows() == -1) result.setEffectRows(rows.size());
                    }
                }
            }
            return result;
        } catch (SQLException error) {
            if (result != null) context.getAccessUtils().close(result);
            throw AccessUtils.translate("update", sql, error, context.getConfig().getDataSource());
        } catch (RuntimeException | Error failure) {
            if (result != null) context.getAccessUtils().close(result);
            throw failure;
        }
    }

    /**
     * 按实体声明的自增列回填空值。驱动可能返回通用键名、真实列名或整行数据。
     *
     * @param params 按写入顺序排列的实体
     * @param handle 按行返回的生成键，驱动可能只返回部分结果
     * @param autoIncrementColumns 实体映射中的自增列
     */
    public static void writeBack(List<?> params, List<Map<String, Object>> handle,
                                 List<AccessField> autoIncrementColumns) {
        if (ListTs.isEmpty(params) || ListTs.isEmpty(autoIncrementColumns)) return;
        var entities = params.iterator();
        for (var keys : handle) {
            if (!entities.hasNext()) break;
            Object target = entities.next();
            if (target == null || keys == null) continue;
            for (var column : autoIncrementColumns) {
                Field field = column.getField();
                if (field == null || ReflectUtil.getFieldValue(target, field) != null) continue;
                for (var key : keys.entrySet()) {
                    boolean anonymous = autoIncrementColumns.size() == 1
                            && KEY_NAME.stream().anyMatch(name -> name.equalsIgnoreCase(key.getKey()));
                    if (key.getValue() != null && (anonymous || column.getColumnName().equalsIgnoreCase(key.getKey()))) {
                        ReflectUtil.setFieldValue(target, field, Convert.convert(field.getType(), key.getValue()));
                        break;
                    }
                }
            }
        }
    }

    /**
     * 执行预编译查询并将结果集交给调用方消费。
     *
     * @param runtimeContext 当前查询、参数及拉取行数
     * @return 待转换的查询结果及持有的语句
     */
    public PsRes query(
            RuntimeContext<?> runtimeContext
    ) {
        PsRes psRes = psOperateFunc(runtimeContext);
        if (psRes != null) return psRes;
        Connection conn = getConnection();
        String sql = runtimeContext.getSql();
        Integer fetchSize = runtimeContext.getConfig().getFetchSize();
        List<Object> args = runtimeContext.getArgs();
        try {
            return ExecutorUtil.executeQuery(conn, sql, new Executor() {
                @Override
                public void setParameters(PreparedStatement pstmt) throws SQLException {
                    /*
                     * 单行查询同时限制驱动返回行数和预取量，避免部分驱动拒绝大于最大行数的预取值。
                     */
                    if (runtimeContext.isFirstOnly()) {
                        pstmt.setMaxRows(1);
                    } else if (fetchSize != null) {
                        pstmt.setFetchSize(fetchSize);
                    }
                    StatementUtils.fillParams(runtimeContext, pstmt, args);
                }
            });

        } catch (SQLException e) {
            throw AccessUtils.translate("query", sql, e, runtimeContext.getConfig().getDataSource());
        }
    }


}
