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
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.orm.AccessField;
import easy4j.infra.dbaccess.orm.OperateType;
import easy4j.infra.dbaccess.orm.RuntimeContext;

import java.util.List;

public class UpdateSql extends AbsISql {

    @Override
    public <T> boolean match(RuntimeContext<T> runtimeContext) {
        return runtimeContext.getOperateType() == OperateType.UPDATE;
    }

    @Override
    public <T> String build(RuntimeContext<T> runtimeContext) {
        String whereSql = runtimeContext.getWhereSql();
        List<AccessField> updateFields = runtimeContext.getColumnInfoList(runtimeContext.getUpdateFields());
        String lastSql = runtimeContext.getLastSql();
        String s;
        if (!updateFields.isEmpty()) {
            s = "update " +
                    runtimeContext.getDotTableName() +
                    SP.SPACE +
                    "set" +
                    SP.SPACE +
                    ListTs.join(SP.COMMA, updateFields.stream().map(e -> e.getEscapeColumnName() + " = "+e.getPlaceHolder()+" ").toList());
        } else {
            s = "update " + runtimeContext.getDotTableName() + SP.SPACE + "set" + SP.SPACE + ListTs.join(SP.COMMA, runtimeContext.getSqlSet());
        }

        s = runtimeContext.getAccessUtils().appendWhere(s,whereSql);

        if (StrUtil.isNotBlank(lastSql)) {
            s += SP.SPACE + lastSql;
        }
        return s;
    }
}
