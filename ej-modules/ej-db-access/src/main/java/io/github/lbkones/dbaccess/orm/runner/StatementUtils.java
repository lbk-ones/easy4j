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

import java.util.Arrays;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.sql.JDBCType;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.dbaccess.orm.handler.TypeHandler;
import io.github.lbkones.dbaccess.orm.handler.DefaultTypeHandler;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.*;
import java.util.Map;

/**
 * 按占位符依次绑定 JDBC 参数，保留类型处理器的优先级。参数类型缓存只允许在同一条语句内共享。
 */
public class StatementUtils {

    public static PreparedStatement fillParams(RuntimeContext<?> runtimeContext, PreparedStatement ps, Object... params) throws SQLException {
        return fillParams(runtimeContext, ps, params == null ? null : Arrays.asList(params), null);
    }

    public static PreparedStatement fillParams(RuntimeContext<?> runtimeContext, PreparedStatement ps, Iterable<?> params) throws SQLException {
        return fillParams(runtimeContext, ps, params, null);
    }

    /**
     * 按驱动支持的方式绑定参数，配置了超时时不能超过当前事务剩余时间。
     *
     * @param runtimeContext 当前语句上下文，可为空
     * @param ps 待绑定的语句
     * @param params 有序参数列表，可为空
     * @param nullTypeCache 单条语句的空值类型缓存，非批处理允许为空
     * @return 原语句
     * @throws SQLException 驱动不接受绑定值或超时配置
     */
    public static PreparedStatement fillParams(RuntimeContext<?> runtimeContext, PreparedStatement ps,
                                               Iterable<?> params, Map<Integer, Integer> nullTypeCache) throws SQLException {
        if (runtimeContext != null && runtimeContext.getQueryTimeoutSeconds() != null) {
            int seconds = runtimeContext.getQueryTimeoutSeconds();
            var source = runtimeContext.getConnectionSource();
            if (source != null && TransactionSynchronizationManager.getResource(source) instanceof ConnectionHolder holder
                    && holder.hasTimeout()) {
                seconds = Math.min(seconds, holder.getTimeToLiveInSeconds());
            }
            ps.setQueryTimeout(seconds);
        }
        if (null == params) {
            return ps;// 无参数
        }

        int paramIndex = 1;//第一个参数从1计数
        for (Object param : params) {
            TypeHandler typeHandler = Wd.getTypeHandler(param);
            JDBCType jdbcType = Wd.getJdbcType(param);
            Object value = Wd.value(param);
            /*
             * 普通参数的默认处理器会重新读取空值元数据。这里保留当前语句的缓存，
             * 自定义处理器仍完整接收空值和显式声明的 JDBC 类型。
             */
            if (typeHandler != null && (value != null || typeHandler != DefaultTypeHandler.INSTANCE)) {
                if (value == null && jdbcType == null) {
                    jdbcType = JDBCType.NULL;
                }
                typeHandler.setParameter(ps, paramIndex++, value, jdbcType);
            } else if (value == null && jdbcType != null && jdbcType != JDBCType.NULL) {
                ps.setNull(paramIndex++, jdbcType.getVendorTypeNumber());
            } else {
                setParam(ps, paramIndex++, value, nullTypeCache);
            }
        }
        return ps;
    }

    /**
     * 绑定单个值。已通过专用方法写入的流、日期、空值等不再调用通用的 setObject。
     *
     * @param ps 当前语句
     * @param paramIndex 从一开始的参数位置
     * @param param 解包后的参数，允许为空
     * @param nullTypeCache 本语句内复用的空值类型，可为空
     * @throws SQLException JDBC 绑定错误
     */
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
            return;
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
            return;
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
