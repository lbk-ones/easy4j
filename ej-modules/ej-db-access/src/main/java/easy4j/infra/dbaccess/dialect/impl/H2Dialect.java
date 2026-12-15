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
package easy4j.infra.dbaccess.dialect.impl;

import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.dialect.AbstractDialect;
import easy4j.infra.dbaccess.dll.H2SqlFieldType;
import org.h2.jdbc.JdbcConnection;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 处理 H2 的分页查询、列类型识别与 JDBC 元数据反向映射。
 * 实例绑定当前访问借用的连接，按上层配置决定是否关闭连接。
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class H2Dialect extends AbstractDialect {

    /**
     * 绑定当前查询使用的数据库连接，单独解析类型名称时不访问数据库。
     *
     * @param connection 读取数据库元数据时需要的 JDBC 连接
     */
    public H2Dialect(Connection connection) {
        super(connection);
    }

    @Override
    public boolean isLob(String typeName) {
        H2SqlFieldType fromDataType1 = H2SqlFieldType.getFromDataType(typeName);
        return fromDataType1 == H2SqlFieldType.CLOB || fromDataType1 == H2SqlFieldType.TEXT;
    }

    /**
     * 根据 H2 的列类型定义反向推断 Java 类型。
     *
     * @param typeName JDBC 类型名，可附带井号和列宽，也可为空
     * @return 首选 Java 类型，未命中时返回 null
     */
    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        return resolveJavaType(typeName, H2SqlFieldType::getFromDataType);
    }

    @Override
    public boolean isJson(String typeName) {
        H2SqlFieldType fromDataType = H2SqlFieldType.getFromDataType(typeName);
        return fromDataType == H2SqlFieldType.JSON;
    }

    /**
     * 依据当前连接的兼容模式生成分页子句。常规模式使用 Druid 能解析的 LIMIT，
     * Oracle、SQL Server 等禁用 LIMIT 的模式保留标准分页语法。
     *
     * @param sql 未追加分页的查询语句，结果顺序由调用者指定
     * @param page 分页条件，页码从 1 开始
     * @return 保留原有排序和参数位置的分页查询
     */
    @Override
    public String getPageSql(String sql, Page<?> page) {
        long offset = (page.getPageNo() - 1L) * page.getPageSize();
        /*
         * Druid 1.2.27 的 H2 防火墙无法解析 OFFSET ... ROWS FETCH NEXT。
         * JDBC 元数据中的 URL 可能丢失 MODE，且会话可以切换模式，因此读取实际驱动能力。
         * 解包取得的连接仍归调用者持有，不能在这里关闭。
         */
        try {
            if (connection != null && connection.isWrapperFor(JdbcConnection.class)
                    && connection.unwrap(JdbcConnection.class).getMode().limit) {
                return sql + " limit " + page.getPageSize() + " offset " + offset;
            }
        } catch (SQLException | UnsupportedOperationException ignored) {
            /*
             * 部分连接代理不允许解包，无法确认 LIMIT 可用时沿用原有标准语法。
             */
        }
        return sql + " offset " + offset + " rows fetch next " + page.getPageSize() + " rows only";
    }

    @Override
    public String strConvertToDate(String str) {

        if (StrUtil.isNotBlank(str)) {
            return "CAST('" + str + "' as TIMESTAMP)";
        } else {
            return str;
        }
    }


    @Override
    public String getDefaultDateTime() {
        return "current_timestamp";
    }
}
