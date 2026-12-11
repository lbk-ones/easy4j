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
import easy4j.infra.dbaccess.dll.OracleFieldType;

import java.sql.Connection;
import java.util.Optional;
/**
 * OracleDialect
 * @author bokun.li
 * @date 2025/10/13
 */
public class OracleDialect extends AbstractDialect {


    public OracleDialect(Connection connection) {
        super(connection);
        
    }

    @Override
    public boolean isLob(String typeName) {
        OracleFieldType fromDataType1 = OracleFieldType.getFromDataType(typeName);
        return fromDataType1 == OracleFieldType.CLOB;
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
    public String getPageSql(String sql, Page<?> page) {
        StringBuilder pageSql = new StringBuilder(sql.length() + 100);
        pageSql.append("select * from ( select row_.*, rownum rownum_ from ( ");
        pageSql.append(sql);
        int start = (page.getPageNo() - 1) * page.getPageSize() + 1;
        pageSql.append(" ) row_ where rownum < ");
        pageSql.append(start + page.getPageSize());
        pageSql.append(" ) where rownum_ >= ");
        pageSql.append(start);
        return pageSql.toString();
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
