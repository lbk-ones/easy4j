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
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.utils.EasyMap;
import easy4j.infra.dbaccess.BeanPropertyHandler;
import easy4j.infra.dbaccess.orm.AccessUtils;
import easy4j.infra.dbaccess.orm.OperateType;
import easy4j.infra.dbaccess.orm.RuntimeContext;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

public class SqlRunner {



    public SqlRunner() {
    }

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
            if (OperateType.getOperateTypeByRunnerType(SqlRunnerTypeEnum.select).contains(operateType)) {
                List<T> handle;
                LogSql.exeBegin(context);
                psRes = jdbcUtils.query(context);
                LogSql.exeEnd(context);
                try {
                    // 返回map
                    if(context.isReturnMap()){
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
            }else if(OperateType.getOperateTypeByRunnerType(SqlRunnerTypeEnum.count).contains(operateType)){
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
                context.setEffectRows(Math.toIntExact(count));
            }else if(OperateType.getOperateTypeByRunnerType(SqlRunnerTypeEnum.exist).contains(operateType)){
                Long count;
                LogSql.exeBegin(context);
                psRes = jdbcUtils.query(context);
                LogSql.exeEnd(context);
                try {
                    Object handle = JdbcResultUtil.firstColumn(psRes.getResultSet());
                    count = Convert.convert(Long.class,handle);
                } catch (SQLException e) {
                    throw AccessUtils.translate("select_exist",context.getSql(),e,context.getConfig().getDataSource());
                }
                context.setExists(count>0);
                context.setEffectRows(Math.toIntExact(count));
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
