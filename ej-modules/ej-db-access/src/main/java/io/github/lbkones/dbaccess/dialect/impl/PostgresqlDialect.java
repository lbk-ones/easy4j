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
package io.github.lbkones.dbaccess.dialect.impl;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.dbaccess.dialect.AbstractDialect;
import io.github.lbkones.dbaccess.dll.PgSQLFieldType;

import java.sql.Connection;

/**
 * 处理 PostgreSQL 的分页查询、列类型识别与 JDBC 元数据反向映射。
 * 实例绑定当前访问借用的连接，按上层配置决定是否关闭连接。
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class PostgresqlDialect extends AbstractDialect {

    /**
     * 绑定当前查询使用的数据库连接，单独解析类型名称时不访问数据库。
     *
     * @param connection 读取数据库元数据时需要的 JDBC 连接
     */
    public PostgresqlDialect(Connection connection) {
        super(connection);
    }

    @Override
    public boolean isLob(String typeName) {
        PgSQLFieldType fromDataType = PgSQLFieldType.getFromDataType(typeName);
        return fromDataType == PgSQLFieldType.TEXT;
    }

    /**
     * 根据 PostgreSQL 的列类型定义反向推断 Java 类型。
     *
     * @param typeName JDBC 类型名，可附带井号和列宽，也可为空
     * @return 首选 Java 类型，未命中时返回 null
     */
    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        return resolveJavaType(typeName, PgSQLFieldType::getFromDataType);
    }

    @Override
    public boolean isJson(String typeName) {
        PgSQLFieldType fromDataType = PgSQLFieldType.getFromDataType(typeName);
        return fromDataType == PgSQLFieldType.JSON || fromDataType == PgSQLFieldType.JSONB;
    }

    /**
     * 使用 PostgreSQL 的 LIMIT 和 OFFSET，保留排序和绑定参数位置。
     *
     * @param sql 已组装的查询，不含分页和结尾分号
     * @param page 页码从一开始，每页条数应大于零
     * @return 当前页的 SQL
     */
    @Override
    public String getPageSql(String sql, Page<?> page) {
        return PageDialect.LIMIT_OFFSET.getPageSql(sql, page);
    }

    @Override
    public String strConvertToDate(String str) {
        if (StrUtil.isNotBlank(str)) {
            return "TO_TIMESTAMP('" + str + "', 'YYYY-MM-DD HH24:MI:SS')";
        } else {
            return str;
        }
    }

    @Override
    public String getDefaultDateTime() {
        return "current_timestamp";
    }
}
