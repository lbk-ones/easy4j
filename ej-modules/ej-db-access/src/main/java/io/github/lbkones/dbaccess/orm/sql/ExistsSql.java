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

import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;

/**
 * 构造存在性检查语句。实例由 SQL 工厂复用，仅使用本次调用的上下文和局部构造器。
 */
public class ExistsSql extends AbsISql {

    /**
     * 判断当前操作是否为存在性检查。
     *
     * @param context 当前操作上下文
     * @param <T> 实体类型
     * @return 操作类型匹配时为真
     */
    @Override
    public <T> boolean match(RuntimeContext<T> context) {
        return context.getOperateType() == OperateType.SELECT_EXIST;
    }

    /**
     * 根据已定界的表名、字段和当前方言组装存在性检查语句，实际参数由执行器绑定。
     *
     * @param context 已完成插件及条件解析的上下文
     * @param <T> 实体类型
     * @return 带占位符的语句
     */
    @Override
    public <T> String build(RuntimeContext<T> context) {
        /*
         * JDBC 将最大返回行数限制为一，命中首行即可结束，无需计算全部匹配行数。
         */
        return new SQL().SELECT("1")
                .FROM(context.getDotTableName())
                .CONDITIONS(context.getWhereSql())
                .LAST(context.getLastSql())
                .toString();
    }
}
