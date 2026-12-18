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

import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;

/**
 * 联表分页查询沿用本次操作已选定的方言，无需再获取或传递连接。
 * 构造器不持有会话状态，连接和绑定参数由原调用上下文管理。
 */
public class JoinPageSql extends JoinSql {

    /**
     * 仅匹配联表取数阶段，分页统计由对应的统计构造器处理。
     *
     * @param runtimeContext 当前查询上下文
     * @param <T> 查询结果类型
     * @return 是否构造联表分页语句
     */
    @Override
    public <T> boolean match(RuntimeContext<T> runtimeContext) {
        return runtimeContext.getOperateType() == OperateType.SELECT_JOIN_PAGE;
    }

    /**
     * 先由联表构造器收集 ON 和 WHERE 的参数，再由分页方言处理完整查询。
     *
     * @param runtimeContext 已提供分页参数和目标方言的上下文
     * @param <T> 查询结果类型
     * @return 保留绑定参数位置的分页 SQL
     */
    @Override
    public <T> String build(RuntimeContext<T> runtimeContext) {
        String query = super.build(runtimeContext).trim();
        return runtimeContext.getDialect().getPageSql(query, runtimeContext.getPage());
    }
}
