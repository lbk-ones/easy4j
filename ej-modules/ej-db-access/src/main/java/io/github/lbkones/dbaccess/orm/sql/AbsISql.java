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
package io.github.lbkones.dbaccess.orm.sql;

import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.sql.dialect.ISqlDialect;
import io.github.lbkones.dbaccess.orm.sql.dialect.SqlDialectFactory;

import java.util.Objects;

public abstract class AbsISql implements ISql {

    @Override
    public <T> String exe(RuntimeContext<T> runtimeContext) {
        String s = exeDialect(runtimeContext);
        if (Objects.equals(s, SP.DASH)) {
            return build(runtimeContext);
        } else {
            return s;
        }
    }

    public String exeDialect(RuntimeContext<?> context) {
        ISqlDialect iSqlDialect = SqlDialectFactory.get(context);
        if (iSqlDialect != null) {
            context.setPsOperateFunction(iSqlDialect);
            return iSqlDialect.build(context);
        } else {
            return SP.DASH;
        }
    }

}
