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
package easy4j.infra.dbaccess.orm.sql;


import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.enums.DbType;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.orm.AccessField;
import easy4j.infra.dbaccess.orm.OperateType;
import easy4j.infra.dbaccess.orm.RuntimeContext;

import java.util.*;
import java.util.stream.Collectors;

public class InsertSql extends AbsISql {

    @Override
    public <T> boolean match(RuntimeContext<T> runtimeContext) {
        return runtimeContext.getOperateType() == OperateType.INSERT;
    }

    @Override
    public <T> String build(RuntimeContext<T> runtimeContext) {
        String dotTableName = runtimeContext.getDotTableName();

        StringBuilder sql = new StringBuilder("insert into " + dotTableName + SP.SPACE);
        List<AccessField> insertFieldsList = runtimeContext.getInsertFields();
        List<AccessField> insertFields = runtimeContext.getColumnInfoList(insertFieldsList);
        List<String> fields = new ArrayList<>();

        for (AccessField insertField : insertFields) {
            String escapeColumnName = insertField.getEscapeColumnName();
            fields.add(escapeColumnName);
        }
        if (!fields.isEmpty()) {
            sql.append("(").append(ListTs.join(SP.SPACE + SP.COMMA + SP.SPACE, fields)).append(")");
        }
        // sql server 的自增需要单独处理
        if (Objects.equals(runtimeContext.getDbType(), DbType.SQL_SERVER.getDb())) {
            sql.append(SP.SPACE);
            List<AccessField> list = runtimeContext.getColumnInfoList().stream().filter(AccessField::isAutoIncrementIs).toList();
            if (!list.isEmpty()) {
                sql.append("output");
                int i = 0;
                for (AccessField accessField : list) {
                    if (i == 0) {
                        sql.append(" ");
                    } else {
                        sql.append(",");
                    }
                    sql.append("inserted.").append(accessField.getEscapeColumnName());
                    i++;
                }
            }
        }
        sql.append(SP.SPACE);
        sql.append("values");
        sql.append(SP.SPACE);

        Map<Integer, List<AccessField>> integerListMap = ListTs.groupBy(insertFieldsList, AccessField::getGroup);
        TreeMap<Integer, List<AccessField>> treeMap = new TreeMap<>(integerListMap);
        List<String> valueList = new ArrayList<>();
        for (Map.Entry<Integer, List<AccessField>> integerListEntry : treeMap.entrySet()) {
            List<AccessField> value = integerListEntry.getValue();
            value.sort(java.util.Comparator.comparing(AccessField::getColumnName));
            String te = "(";
            te += value.stream().map(AccessField::getPlaceHolder).collect(Collectors.joining(SP.COMMA));
            te += ")";
            valueList.add(te);
        }
        String join = ListTs.join(SP.COMMA, valueList);
        sql.append(join);
        String lastSql = runtimeContext.getLastSql();
        if (StrUtil.isNotBlank(lastSql)) {
            sql.append(SP.SPACE).append(lastSql);
        }
        return sql.toString();
    }
}
