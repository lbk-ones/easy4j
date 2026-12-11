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
package easy4j.infra.dbaccess.orm.runner;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.dbaccess.orm.*;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.lang.reflect.Field;
import java.sql.*;
import java.util.*;
import java.util.function.Function;

@Slf4j
@Getter
public class JdbcUtils {

    public static final List<String> KEY_NAME = ListTs.asList("GENERATED_KEYS", "GENERATED_KEY");

    private final Connection connection;

    public JdbcUtils(Connection connection) {
        this.connection = connection;
    }

    PsRes psOperateFunc(RuntimeContext<?> context) {
        Function<RuntimeContext<?>, PsRes> psOperateFunction = context.getPsOperateFunction();
        if (psOperateFunction != null) {
            return psOperateFunction.apply(context);
        }
        return null;
    }

    /**
     * 增删改
     *
     * @return 影响行数
     */
    public PsRes update(RuntimeContext<?> runtimeContext) {
        PsRes psRes = psOperateFunc(runtimeContext);
        if (psRes != null) return psRes;
        String sql = runtimeContext.getSql();
        List<Object> args = runtimeContext.getArgs();
        Connection connection1 = getConnection();
        OperateType operateType = runtimeContext.getOperateType();
        List<?> params = runtimeContext.getParams();
        boolean isInsert = operateType == OperateType.INSERT;
        AccessUtils accessUtils = runtimeContext.getAccessUtils();
        ResultSet generatedKeys = null;
        PsRes psRes2 = null;
        k:
        {
            if (isInsert) {
                try {
                    List<AccessField> autoIncrementColumns = runtimeContext.getAutoIncrementList();
                    psRes2 = ExecutorUtil.executeUpdate(connection1, sql, new Executor() {
                        @Override
                        public void setParameters(PreparedStatement pstmt) throws SQLException {
                            StatementUtils.fillParams(runtimeContext, pstmt, args.toArray(new Object[]{}));
                        }
                    }, Statement.RETURN_GENERATED_KEYS);
                    int effectRows = psRes2.getEffectRows();
                    // 回写
                    generatedKeys = psRes2.getStatement().getGeneratedKeys();
                    if (generatedKeys == null) break k;
                    List<Map<String, Object>> handle = JdbcResultUtil.readMaps(generatedKeys);
                    writeBack(params, handle, autoIncrementColumns);
                    // fix 有些数据库 比如 sqlserver 设置了 RETURN_GENERATED_KEYS  insert into values (),() 返回的行数为-1
                    if (effectRows == -1) {
                        psRes2.setEffectRows(handle.size());
                    }
                } catch (SQLException e) {
                    throw AccessUtils.translate("update", sql, e, runtimeContext.getConfig().getDataSource());
                } finally {
                    accessUtils.close(generatedKeys);
                }
            } else {
                try {
                    psRes2 = ExecutorUtil.executeUpdate(connection1, sql, new Executor() {
                        @Override
                        public void setParameters(PreparedStatement pstmt) throws SQLException {
                            StatementUtils.fillParams(runtimeContext, pstmt, args.toArray(new Object[]{}));
                        }
                    },null);
                } catch (SQLException e) {
                    throw AccessUtils.translate("update", sql, e, runtimeContext.getConfig().getDataSource());
                }
            }
        }
        return psRes2;


    }

    /**
     * 将部分结果写回参数传参
     *
     * @param params               传进来的对象
     * @param handle               回写的结果
     * @param autoIncrementColumns 自增的字段
     */
    public static void writeBack(List<?> params, List<Map<String, Object>> handle, List<AccessField> autoIncrementColumns) {
        for (int i1 = 0; i1 < params.size(); i1++) {
            Object param = params.get(i1);
            // 讲道理这里不会为null 但是严谨一点 还是判断一下
            if (param == null) continue;
            Class<?> aClass = param.getClass();
            Map<String, Object> stringObjectMap = ListTs.get(handle, i1);
            if (stringObjectMap == null) continue;
            int lastIndex = 0;
            for (Map.Entry<String, Object> stringObjectEntry : stringObjectMap.entrySet()) {
                String fieldName = stringObjectEntry.getKey();
                Object value = stringObjectEntry.getValue();
                // 标准名称
                if (KEY_NAME.stream().anyMatch(e -> StrUtil.equals(fieldName, e))) {
                    if (autoIncrementColumns.size() == 1) {
                        AccessField accessField = autoIncrementColumns.get(lastIndex);
                        Field field = accessField.getField();
                        Object fieldValue = ReflectUtil.getFieldValue(param, field);
                        if (fieldValue == null) {
                            Object convert = Convert.convert(field.getType(), value);
                            ReflectUtil.setFieldValue(param, field, convert);
                        }
                    } else if (autoIncrementColumns.size() > 1) {
                        AccessField accessField = ListTs.get(autoIncrementColumns, lastIndex);
                        if (accessField != null) {
                            Field field = accessField.getField();
                            Object fieldValue = ReflectUtil.getFieldValue(param, field);
                            if (fieldValue == null) {
                                Object convert = Convert.convert(field.getType(), value);
                                ReflectUtil.setFieldValue(param, field, convert);
                            }

                        }
                        if (lastIndex == autoIncrementColumns.size() - 1) {
                            lastIndex = 0;
                        } else {
                            lastIndex++;
                        }
                    }
                    continue;
                }
                // 非标准名称处理
                String camelCase = StrUtil.toCamelCase(fieldName.toLowerCase());
                Field field = ReflectUtil.getField(aClass, camelCase);
                Object fieldValue = ReflectUtil.getFieldValue(param, field);
                if (fieldValue != null) {
                    continue;
                }
                if (field != null) {
                    Object convert = Convert.convert(field.getType(), value);
                    ReflectUtil.setFieldValue(param, camelCase, convert);
                } else {
                    field = ReflectUtil.getField(aClass, fieldName);
                    if (field != null) {
                        Object convert = Convert.convert(field.getType(), value);
                        ReflectUtil.setFieldValue(param, fieldName, convert);
                    } else {
                        log.info("not found auto increment keys {}", fieldName);
                    }
                }
            }
        }
    }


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
                    if (fetchSize != null) {
                        pstmt.setFetchSize(fetchSize);
                    }
                    StatementUtils.fillParams(runtimeContext, pstmt, args.toArray(new Object[]{}));
                }
            });

        } catch (SQLException e) {
            throw AccessUtils.translate("query", sql, e, runtimeContext.getConfig().getDataSource());
        }
    }


}