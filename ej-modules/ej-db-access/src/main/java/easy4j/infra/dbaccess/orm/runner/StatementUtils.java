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

import java.util.Arrays;
import io.github.lbkones.pure.collection.ArrayUtil;
import java.sql.JDBCType;
import io.github.lbkones.pure.bean.Convert;
import easy4j.infra.dbaccess.orm.RuntimeContext;
import easy4j.infra.dbaccess.orm.conditions.wd.Wd;
import easy4j.infra.dbaccess.orm.handler.TypeHandler;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.*;
import java.util.Map;

public class StatementUtils {

    public static PreparedStatement fillParams(RuntimeContext<?> runtimeContext, PreparedStatement ps, Object... params) throws SQLException {
        if (ArrayUtil.isEmpty(params)) {
            return ps;
        }
        return fillParams(runtimeContext, ps, Arrays.asList(params));
    }

    public static PreparedStatement fillParams(RuntimeContext<?> runtimeContext, PreparedStatement ps, Iterable<?> params) throws SQLException {
        return fillParams(runtimeContext, ps, params, null);
    }

    public static PreparedStatement fillParams(RuntimeContext<?> runtimeContext, PreparedStatement ps, Iterable<?> params, Map<Integer, Integer> nullTypeCache) throws SQLException {
        if (null == params) {
            return ps;// 无参数
        }

        int paramIndex = 1;//第一个参数从1计数
        for (Object param : params) {
            TypeHandler typeHandler = Wd.getTypeHandler(param);
            JDBCType jdbcType = Wd.getJdbcType(param);
            Object value = Wd.value(param);
            if (typeHandler != null) {
                if (value == null) {
                    jdbcType = JDBCType.NULL;
                }
                typeHandler.setParameter(ps, paramIndex++, value, jdbcType);
            } else {
                setParam(ps, paramIndex++, value, nullTypeCache);
            }
        }
        return ps;
    }

    public static void setParam(PreparedStatement ps, int paramIndex, Object param, Map<Integer, Integer> nullTypeCache) throws SQLException {
        if (null == param) {
            Integer type = (null == nullTypeCache) ? null : nullTypeCache.get(paramIndex);
            if (null == type) {
                type = getTypeOfNull(ps, paramIndex);
                if (null != nullTypeCache) {
                    nullTypeCache.put(paramIndex, type);
                }
            }
            ps.setNull(paramIndex, type);
        }

        // 日期特殊处理，默认按照时间戳传入，避免毫秒丢失
        if (param instanceof java.util.Date) {
            if (param instanceof Date) {
                ps.setDate(paramIndex, (Date) param);
            } else if (param instanceof Time) {
                ps.setTime(paramIndex, (Time) param);
            } else {
                ps.setTimestamp(paramIndex, Convert.convert(Timestamp.class, param));
            }
            return;
        }

        // 针对大数字类型的特殊处理
        if (param instanceof Number) {
            if (param instanceof BigDecimal) {
                // BigDecimal的转换交给JDBC驱动处理
                ps.setBigDecimal(paramIndex, (BigDecimal) param);
                return;
            }
            if (param instanceof BigInteger) {
                // BigInteger转为BigDecimal
                ps.setBigDecimal(paramIndex, new BigDecimal((BigInteger) param));
                return;
            }
            // 忽略其它数字类型，按照默认类型传入
        }

        //InputStream，解决oracle情况下setObject(inputStream)报错问题，java.sql.SQLException: 无效的列类型
        if (param instanceof InputStream) {
            ps.setBinaryStream(paramIndex, (InputStream) param);
            return;
        }

        //java.sql.Blob
        if (param instanceof Blob) {
            ps.setBlob(paramIndex, (Blob) param);
        }


        // 其它参数类型
        ps.setObject(paramIndex, param);
    }

    public static int getTypeOfNull(PreparedStatement ps, int paramIndex) {
        int sqlType = Types.VARCHAR;

        final ParameterMetaData pmd;
        try {
            pmd = ps.getParameterMetaData();
            if (pmd == null) {
                return sqlType;
            }
            sqlType = pmd.getParameterType(paramIndex);
        } catch (SQLException ignore) {
            // ignore
            // log.warn("Null param of index [{}] type get failed, by: {}", paramIndex, e.getMessage());
        }catch (Exception ignored){

        }

        return sqlType;
    }

}
