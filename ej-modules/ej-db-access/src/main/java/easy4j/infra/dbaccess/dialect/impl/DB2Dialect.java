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
import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.dialect.AbstractDialect;
import easy4j.infra.dbaccess.dll.DB2FieldType;
import easy4j.infra.dbaccess.dll.OracleFieldType;

import java.sql.Connection;
import java.util.Optional;

/**
 * 生成 Db2 方言的查询和类型映射。分页 SQL 同时供普通查询和联表查询使用。
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class DB2Dialect extends AbstractDialect {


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
        int size = page.getPageSize();
        long offset = (page.getPageNo() - 1L) * size;
        /*
         * Druid 1.2.27 的 Db2 解析器会拒绝 OFFSET ... ROWS FETCH FIRST，
         * 即使偏移量为零也会拦截。首页只需限制行数，后续页使用 Db2 的 LIMIT 语法。
         */
        if (offset == 0) {
            return sql + " FETCH FIRST " + size + " ROWS ONLY";
        }
        if (getMajorVersion() >= 11) {
            return sql + " LIMIT " + size + " OFFSET " + offset;
        }
        /*
         * 老版本使用行号截取闭区间，外层按行号恢复结果顺序。
         */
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

    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        typeName = ListTs.get(StrUtil.splitFields(typeName, "#"), 0);
        return Optional.ofNullable(OracleFieldType.getFromDataType(typeName)).map(OracleFieldType::getJavaTypes).map(e -> e.length > 0 ? e[0] : null).orElse(null);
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
