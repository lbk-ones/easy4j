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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.orm.AccessField;
import easy4j.infra.dbaccess.orm.OperateType;
import easy4j.infra.dbaccess.orm.RuntimeContext;

import java.util.List;

// select * from table where xxx
public class QuerySql extends AbsISql {

    @Override
    public <T> boolean match(RuntimeContext<T> runtimeContext) {
        return runtimeContext.getOperateType() == OperateType.SELECT;
    }

    @Override
    public <T> String build(RuntimeContext<T> runtimeContext) {
        StringBuilder TEMP = new StringBuilder("select");
        List<String> selectFields = runtimeContext.getEscapeSelectFields();
        // 1
        if (ListTs.isNotEmpty(selectFields)) {
            TEMP.append(SP.SPACE).append(ListTs.join(SP.COMMA, selectFields));
        } else {
            List<AccessField> columnInfoList = runtimeContext.getColumnInfoList();
            if (columnInfoList.stream().anyMatch(e -> StrUtil.isNotBlank(e.getAlias()))) {
                int k = 0;
                for (AccessField accessField : columnInfoList) {
                    TEMP.append(SP.SPACE);
                    if (k != 0) {
                        TEMP.append(SP.COMMA);
                    }
                    TEMP.append(StrUtil.blankToDefault(accessField.getAlias(), accessField.getEscapeColumnName()));
                    k++;
                }
            } else {
                TEMP.append(SP.SPACE).append("*");
            }

        }
        TEMP.append(" from ");

        // 2
        TEMP.append(runtimeContext.getDotTableName());

        // 3
        String whereSql = runtimeContext.getWhereSql();

        TEMP = new StringBuilder(runtimeContext.getAccessUtils().appendWhere(TEMP.toString(), whereSql));

        String lastSql = runtimeContext.getLastSql();
        if (StrUtil.isNotBlank(lastSql)) {
            TEMP.append(SP.SPACE).append(lastSql);
        }
        return TEMP.toString().trim();
    }
}
