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
package io.github.lbkones.mybatisplus;

import io.github.lbkones.dbaccess.helper.PgObjectSupport;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 为 PostgreSQL 的 jsonb 字段绑定已序列化的字符串。仅写入非空值时需要驱动，
 * 语句和结果集由 MyBatis 管理。
 * <pre>
 *   {@code @TableField(jdbcType = JdbcType.OTHER, typeHandler = JsonbTypeHandler.class)}
 *   private String testStrJsonB;
 * </pre>
 */
public class JsonbTypeHandler extends BaseTypeHandler<String> {
    private static final String JSONB_TYPE = "jsonb";

    /**
     * 直接绑定 jsonb 文本，不按主库配置转换，兼容当前语句使用其他数据源的场景。
     *
     * @param ps 当前预编译语句
     * @param i 从 1 开始的参数位置
     * @param parameter 非空 JSON 文本
     * @param jdbcType 映射声明的 JDBC 类型，允许为空，绑定类型固定为 jsonb
     * @throws SQLException 缺少 PostgreSQL 驱动或 JDBC 参数绑定失败
     */
    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setObject(i, PgObjectSupport.create(JSONB_TYPE, parameter));
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return rs.getString(columnName);
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return rs.getString(columnIndex);
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return cs.getString(columnIndex);
    }
}
