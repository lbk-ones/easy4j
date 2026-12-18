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
package io.github.lbkones.dbaccess.orm.sql.dialect;

import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;

/**
 * 通过 JDBC 批处理逐个绑定主键执行修改，复用公共条件和事务管理。
 */
public class JdbcBatchUpdateByPrimaryKeysSql extends JdbcKeyBatch {
    /**
     * 只接管批量主键修改操作。
     *
     * @param context 当前语句上下文
     * @return 是否使用本方言
     */
    @Override
    public boolean match(RuntimeContext<?> context) {
        return context.getOperateType() == OperateType.UPDATE && context.isBatchIs();
    }
}
