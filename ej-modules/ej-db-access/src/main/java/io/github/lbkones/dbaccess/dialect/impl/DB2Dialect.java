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
import io.github.lbkones.dbaccess.dll.DB2FieldType;

import java.sql.Connection;
import java.util.function.IntSupplier;

/**
 * 生成 Db2 方言的查询和类型映射。分页 SQL 同时供普通查询和联表查询使用。
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class DB2Dialect extends AbstractDialect {

    /**
     * Db2 开始支持 LIMIT 和 OFFSET 的主版本号，也是离线生成时采用的版本。
     */
    private static final int LIMIT_VERSION = 11;

    /**
     * 使用当前查询连接读取 Db2 版本，连接由调用方管理。
     *
     * @param connection 执行查询的数据库连接
     */
    public DB2Dialect(Connection connection) {
        super(connection);
    }

    /**
     * 在保留原查询排序和绑定参数顺序的前提下，按页截取 Db2 查询结果。
     *
     * @param sql 未附加分页子句的查询，跨页排序由调用方指定
     * @param page 页码从 1 开始，页大小为本次最多返回的行数
     * @return 可交给 Druid 的 Db2 防火墙解析的分页查询
     */
    @Override
    public String getPageSql(String sql, Page<?> page) {
        return paginate(sql, page, this::getMajorVersion);
    }

    /**
     * 离线生成时按 Db2 11 及以上版本处理，不依赖会话或数据库元数据。
     */
    public static final PageDialect PAGING = (sql, page) -> paginate(sql, page, () -> LIMIT_VERSION);

    /**
     * 按 Db2 版本选择分页语法。Druid 1.2.27 无法解析 OFFSET ... ROWS FETCH FIRST，
     * 首页直接使用 FETCH FIRST。后续页优先使用 LIMIT，旧版使用行号截取闭区间。
     *
     * @param sql 未附加分页的查询语句
     * @param page 页码从一开始，每页条数应大于零
     * @param majorVersion 仅查询第二页及以后才需要获取的数据库主版本号
     * @return 保留原查询及参数顺序的分页 SQL
     * @throws IllegalArgumentException 查询或分页条件不合法
     */
    private static String paginate(String sql, Page<?> page, IntSupplier majorVersion) {
        sql = PageDialect.prepareQuery(sql, page);
        int size = page.getPageSize();
        long offset = (page.getPageNo() - 1L) * size;
        if (offset == 0) {
            return sql + " FETCH FIRST " + size + " ROWS ONLY";
        }
        if (majorVersion.getAsInt() >= LIMIT_VERSION) {
            return sql + " LIMIT " + size + " OFFSET " + offset;
        }
        return "SELECT * FROM ( SELECT B.*, ROWNUMBER() OVER() AS RN FROM ( "
                + sql + " ) AS B ) AS A WHERE A.RN BETWEEN "
                + (offset + 1) + " AND " + (offset + size) + " ORDER BY A.RN";
    }

    @Override
    public String strConvertToDate(String str) {
        if (StrUtil.isNotBlank(str)) {
            return "TIMESTAMP_FORMAT('" + str + "', 'YYYY-MM-DD HH:MI:SS')";
        } else {
            return str;
        }
    }

    @Override
    public boolean isLob(String typeName) {
        DB2FieldType fromDataType1 = DB2FieldType.getFromDataType(typeName);
        return fromDataType1 == DB2FieldType.CLOB;
    }

    /**
     * 根据 Db2 的列类型定义反向推断 Java 类型。
     *
     * @param typeName JDBC 类型名，可附带井号和列宽，也可为空
     * @return 首选 Java 类型，未命中时返回 null
     */
    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        return resolveJavaType(typeName, DB2FieldType::getFromDataType);
    }

    @Override
    public boolean isJson(String typeName) {
        return false;
    }

    @Override
    public String getDefaultDateTime() {
        return "current_timestamp";
    }
}
