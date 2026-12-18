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
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.dbaccess.BeanPropertyHandler;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/**
 * 在一次 SQL 调用内完成绑定、执行、结果转换和日志输出。
 * 无论转换是否成功都关闭结果集和语句，连接仍由外层的访问上下文统一释放。
 */
public class SqlRunner {

    /**
     * 创建无状态执行器，执行时从上下文获得连接。
     */
    public SqlRunner() {
    }

    /**
     * 按操作类型写回结果或受影响的行数，异常交给外层插件链和事务处理。
     *
     * @param context 已解析好 SQL 和参数的操作上下文
     * @param <T> 查询实体或写入对象的类型
     */
    public <T> void run(RuntimeContext<T> context) {
        Connection connection = context.getConnection();
        AccessUtils accessUtils = context.getAccessUtils();
        accessUtils.assertNotNull(connection,"connection");

        JdbcUtils jdbcUtils = new JdbcUtils(connection);
        Class<T> clazz = context.getClazz();
        OperateType operateType = context.getOperateType();
        PsRes psRes = null;
        try{
            // query
            if (operateType.getRunnerType() == SqlRunnerTypeEnum.select) {
                List<T> handle;
                LogSql.exeBegin(context);
                psRes = jdbcUtils.query(context);
                LogSql.exeEnd(context);
                try {
                    if (context.isScalarResult()) {
                        /*
                         * 原生标量投影只读取首列。保留 SQL NULL 的位置，不把它替换为数字零。
                         */
                        List<T> rows = JdbcResultUtil.readRows(psRes.getResultSet(), row -> {
                            Object value = row.getObject(1);
                            return value == null ? null : Convert.convert(clazz, value);
                        });
                        context.setResultList(rows);
                        context.setEffectRows(rows.size());
                    } else if (context.isReturnMap()) {
                        List<Map<String, Object>> handle1 = JdbcResultUtil.readMaps(psRes.getResultSet());
                        List<EasyMap<String, Object>> list = new ArrayList<>();
                        if (context.isResultFieldToCamel()) {
                            for (Map<String, Object> stringObjectMap : handle1) {
                                EasyMap<String, Object> objectObjectEasyMap = EasyMap.get();
                                Set<Map.Entry<String, Object>> entries = stringObjectMap.entrySet();
                                for (Map.Entry<String, Object> entry : entries) {
                                    String key = entry.getKey();
                                    Object value = entry.getValue();
                                    objectObjectEasyMap.put(StrUtil.toCamelCase(key.toLowerCase()),value);
                                }
                                list.add(objectObjectEasyMap);
                            }
                        }else{
                            list = handle1.stream().map(EasyMap::of).toList();
                        }
                        context.setResultMapList(list);
                        context.setEffectRows(list.size());
                    }else{
                        BeanPropertyHandler<T> tBeanListHandler = new BeanPropertyHandler<>(clazz);
                        handle = tBeanListHandler.handle(psRes.getResultSet());
                        context.setResultList(handle);
                        context.setEffectRows(handle.size());
                    }
                } catch (SQLException e) {
                    throw AccessUtils.translate("select_run",context.getSql(),e,context.getConfig().getDataSource());

                }
            }else if(operateType.getRunnerType() == SqlRunnerTypeEnum.count){
                Long count;
                LogSql.exeBegin(context);
                psRes = jdbcUtils.query(context);
                LogSql.exeEnd(context);
                try {
                    Object handle = JdbcResultUtil.firstColumn(psRes.getResultSet());
                    count = Convert.convert(Long.class,handle);
                } catch (SQLException e) {
                    throw AccessUtils.translate("select_count",context.getSql(),e,context.getConfig().getDataSource());

                }
                context.setCount(count);
                context.setEffectRows((int) Math.min(count, Integer.MAX_VALUE));
            } else if (operateType.getRunnerType() == SqlRunnerTypeEnum.exist) {
                LogSql.exeBegin(context);
                psRes = jdbcUtils.query(context);
                LogSql.exeEnd(context);
                try {
                    /*
                     * 内置存在性查询只取常量 1 的首行。兼容自定义方言返回计数或空结果集。
                     */
                    Object first = JdbcResultUtil.firstColumn(psRes.getResultSet());
                    boolean exists = first != null && Convert.convert(Long.class, first) > 0;
                    context.setExists(exists);
                    context.setEffectRows(exists ? 1 : 0);
                } catch (SQLException failure) {
                    throw AccessUtils.translate("select_exist", context.getSql(), failure, context.getDataSource());
                }
            } else {
                LogSql.exeBegin(context);
                psRes = jdbcUtils.update(context);
                LogSql.exeEnd(context);
                context.setEffectRows(psRes.getEffectRows());
            }
            LogSql.print(context);
        }finally {
            accessUtils.close(psRes);
        }

    }
}
