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
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.orm.OperateType;
import easy4j.infra.dbaccess.orm.RuntimeContext;

/**
 * 截断
 */
public class TruncateSql extends AbsISql{

    @Override
    public <T> boolean match(RuntimeContext<T> runtimeContext) {
        return runtimeContext.getOperateType() == OperateType.TRUNCATE;
    }

    @Override
    public <T> String build(RuntimeContext<T> runtimeContext) {
        String sql  = "truncate table "+runtimeContext.getDotTableName();
        String dbType = runtimeContext.getDbType();
        if(StrUtil.equals(dbType, DbType.POSTGRE_SQL.getDb())){
            sql += SP.SPACE + "restart identity";
        }
        if(StrUtil.equals(dbType, DbType.DB2.getDb())){
            sql += SP.SPACE + "immediate";
        }
        return sql;
    }
}
