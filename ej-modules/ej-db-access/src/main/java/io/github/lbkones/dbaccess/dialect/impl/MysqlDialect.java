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
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.dbaccess.dialect.AbstractDialect;
import io.github.lbkones.dbaccess.dll.MySQLFieldType;

import java.sql.Connection;
import java.util.List;

/**
 * 处理 MySQL 的分页查询、列类型识别与 JDBC 元数据反向映射。
 * 实例绑定当前访问借用的连接，按上层配置决定是否关闭连接。
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class MysqlDialect extends AbstractDialect {

    /**
     * 绑定当前查询使用的数据库连接，单独解析类型名称时不访问数据库。
     *
     * @param connection 读取数据库元数据时需要的 JDBC 连接
     */
    public MysqlDialect(Connection connection) {
        super(connection);
    }

    @Override
    public boolean isLob(String typeName) {
        return MySQLFieldType.getFromDataType(typeName) == MySQLFieldType.LONGTEXT;
    }

    /**
     * 保留 MySQL 单比特列的整数映射，多比特列使用类型定义中的字节数组。
     *
     * @param typeName JDBC 类型名，可附带井号和列宽，也可为空
     * @return 首选 Java 类型，未命中时返回 null
     */
    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        List<String> parts = StrUtil.splitFields(typeName, "#");
        MySQLFieldType type = MySQLFieldType.getFromDataType(ListTs.get(parts, 0));
        if (type == MySQLFieldType.BIT && "1".equals(ListTs.get(parts, 1))) {
            return int.class;
        }
        return type == null ? null : type.preferredJavaType();
    }

    @Override
    public boolean isJson(String typeName) {
        return MySQLFieldType.getFromDataType(typeName) == MySQLFieldType.JSON;
    }

    /**
     * 使用 MySQL 的逗号分页，先计算行偏移量再限制条数。
     *
     * @param sql 已组装的查询，不含分页和结尾分号
     * @param page 页码从一开始，每页条数应大于零
     * @return 当前页的 SQL
     */
    @Override
    public String getPageSql(String sql, Page<?> page) {
        return PageDialect.LIMIT_COMMA.getPageSql(sql, page);
    }

    @Override
    public String strConvertToDate(String str) {
        if (StrUtil.isNotBlank(str)) {
            return "CAST('" + str + "' AS DATETIME)";
        } else {
            return str;
        }
    }

    @Override
    public String getDefaultDateTime() {
        return "current_date";
    }
}
