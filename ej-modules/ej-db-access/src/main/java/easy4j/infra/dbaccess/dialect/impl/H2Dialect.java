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
import easy4j.infra.dbaccess.dll.H2SqlFieldType;

import java.sql.Connection;
import java.util.Optional;
/**
 * H2Dialect
 * @author bokun.li
 * @date 2025/10/13
 */
public class H2Dialect extends AbstractDialect {

    public H2Dialect(Connection connection) {
        super(connection);

    }

    @Override
    public boolean isLob(String typeName) {
        H2SqlFieldType fromDataType1 = H2SqlFieldType.getFromDataType(typeName);
        return fromDataType1 == H2SqlFieldType.CLOB || fromDataType1 == H2SqlFieldType.TEXT;
    }

    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        typeName = ListTs.get(StrUtil.splitFields(typeName, "#"), 0);
        return Optional.ofNullable(H2SqlFieldType.getFromDataType(typeName)).map(H2SqlFieldType::getJavaTypes).map(e -> e.length > 0 ? e[0] : null).orElse(null);
    }

    @Override
    public boolean isJson(String typeName) {
        H2SqlFieldType fromDataType = H2SqlFieldType.getFromDataType(typeName);
        return fromDataType == H2SqlFieldType.JSON;
    }

    @Override
    public String getPageSql(String sql, Page<?> page) {
        StringBuilder pageSql = new StringBuilder(sql.length() + 100);
        pageSql.append(sql);
        int start = (page.getPageNo() - 1) * page.getPageSize();
        pageSql.append(" limit ").append(start).append(",").append(page.getPageSize());
        return pageSql.toString();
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
