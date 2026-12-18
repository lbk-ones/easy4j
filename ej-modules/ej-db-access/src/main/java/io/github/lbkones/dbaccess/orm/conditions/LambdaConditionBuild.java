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
import io.github.lbkones.pure.bean.LambdaUtil;

/**
 * 将 Lambda 字段引用转换为字符串列名，复用查询和更新构造器的字段处理。
 */
public abstract class LambdaConditionBuild<T, B> implements StCondition<B, SFunction<T, ?>> {

    protected abstract StCondition<?, String> columnBuilder();

    @SafeVarargs
    public final String[] names(SFunction<T, ?>... columns) {
        String[] names = new String[columns.length];
        for (int index = 0; index < columns.length; index++) {
            names[index] = LambdaUtil.getFieldName(columns[index]);
        }
        return names;
    }

    @Override
    @SafeVarargs
    public final B select(SFunction<T, ?>... columns) {
        return select(true, columns);
    }

    @Override
    @SafeVarargs
    public final B select(boolean option, SFunction<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().select(names(columns)));
    }

    @Override
    @SafeVarargs
    public final B groupBy(SFunction<T, ?>... columns) {
        return groupBy(true, columns);
    }

    @Override
    @SafeVarargs
    public final B groupBy(boolean option, SFunction<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().groupBy(names(columns)));
    }

    @Override
    @SafeVarargs
    public final B asc(SFunction<T, ?>... columns) {
        return asc(true, columns);
    }

    @Override
    @SafeVarargs
    public final B asc(boolean option, SFunction<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().asc(names(columns)));
    }

    @Override
    @SafeVarargs
    public final B desc(SFunction<T, ?>... columns) {
        return desc(true, columns);
    }

    @Override
    @SafeVarargs
    public final B desc(boolean option, SFunction<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().desc(names(columns)));
    }
}
