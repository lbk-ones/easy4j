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
package io.github.lbkones.dbaccess.orm.handler;

import java.sql.JDBCType;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.dbaccess.orm.runner.StatementUtils;

import java.lang.reflect.Type;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 默认类型转换器实现
 */
public class DefaultTypeHandler extends BaseTypeHandler<Object> implements TypeHandler<Object>{

    public static final DefaultTypeHandler INSTANCE = new DefaultTypeHandler();

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Object parameter, JDBCType jdbcType) throws SQLException {
        StatementUtils.setParam(ps,i,parameter,null);
    }

    @Override
    public Object getNullableResult(ResultSet rs, String columnName) throws SQLException {
        Type rawType = getRawType();
        Class<?> rawType1 = (Class<?>) rawType;
        return JdbcHelper.getResultSetValue(rs, columnName, rawType1);
    }

    @Override
    public Object getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        Type rawType = getRawType();
        Class<?> rawType1 = (Class<?>) rawType;
        return JdbcHelper.getResultSetValue(rs, columnIndex, rawType1);
    }

    @Override
    public Object getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return cs.getObject(columnIndex);
    }
}
