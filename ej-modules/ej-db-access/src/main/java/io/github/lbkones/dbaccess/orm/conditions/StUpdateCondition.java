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
package io.github.lbkones.dbaccess.orm.conditions;

/**
 * 标准更新条件抽象
 *
 * @param <T>
 * @param <S>
 * @author bokun.li
 * @since 2.1.5
 */
public interface StUpdateCondition<T, S> extends St{

    T set(boolean condition, S column, Object val);

    /**
     * 条件成立时添加赋值表达式，参数与 WHERE 片段分开解析，按 SQL 中的顺序绑定。
     *
     * @param condition 为假时忽略此项更新
     * @param setSql 应用控制的赋值表达式，如 {@code amount = amount + :delta}
     * @param params 位置参数或单个命名参数 Map，不能在同一片段混用
     * @return 当前更新构造器
     */
    T setSql(boolean condition, String setSql, Object... params);

    T setIncrBy(boolean condition, S column, Number val);

    T setDecrBy(boolean condition, S column, Number val);
    
}
