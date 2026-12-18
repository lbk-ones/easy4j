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
package io.github.lbkones.dbaccess.dll.op.impl.tc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.op.OpContext;
/**
 * 为 PostgreSQL 及兼容产品生成通用表约束，实例仅绑定当前表的上下文。
 *
 * @author bokun.li
 * @date 2025/8/23
 */
public class PgOpTableConstraints extends AbstractOpTableConstraints {

    /**
     * 产品未覆盖表级约束时，依据基础方言匹配。
     *
     * @param opContext 提供真实产品和基础类型的操作上下文
     * @return 采用 PostgreSQL 表级约束规则时返回真
     */
    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getBaseDbType();
        return DbType.POSTGRE_SQL.getDb().equals(dbType);
    }
}
