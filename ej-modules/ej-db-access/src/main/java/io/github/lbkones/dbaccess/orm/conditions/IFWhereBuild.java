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

import io.github.lbkones.pure.bean.SFunction;

public abstract class IFWhereBuild<T> extends LambdaConditionBuild<T, IFWhereBuild<T>> implements IWhere {

    @Override
    public abstract IFWhereBuild<T> withLogicOperator(LogicOperator operator);

    /**
     * 构造可传给 select、groupBy、asc 或 desc 的字段引用数组。
     */
    @SafeVarargs
    public static <T> SFunction<T, ?>[] columns(SFunction<T, ?>... columns) {
        // 新数组只接收本次调用中已按 T 校验的字段引用。
        @SuppressWarnings("unchecked")
        SFunction<T, ?>[] copy = (SFunction<T, ?>[]) new SFunction<?, ?>[columns.length];
        System.arraycopy(columns, 0, copy, 0, columns.length);
        return copy;
    }

    @Override
    public IFWhereBuild<T> optionDo(boolean option, VoidFunc func) {
        if (option && func != null) {
            func.call();
        }
        return this;
    }

}
