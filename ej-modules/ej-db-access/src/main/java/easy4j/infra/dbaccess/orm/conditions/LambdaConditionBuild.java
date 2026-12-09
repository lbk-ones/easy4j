package easy4j.infra.dbaccess.orm.conditions;

import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;

/**
 * 将 Lambda 字段引用转换为字符串列名，复用查询和更新构造器的字段处理。
 */
public abstract class LambdaConditionBuild<T, B> implements StCondition<B, Func1<T, ?>> {

    protected abstract StCondition<?, String> columnBuilder();

    @SafeVarargs
    public final String[] names(Func1<T, ?>... columns) {
        String[] names = new String[columns.length];
        for (int index = 0; index < columns.length; index++) {
            names[index] = LambdaUtil.getFieldName(columns[index]);
        }
        return names;
    }

    @Override
    @SafeVarargs
    public final B select(Func1<T, ?>... columns) {
        return select(true, columns);
    }

    @Override
    @SafeVarargs
    public final B select(boolean option, Func1<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().select(names(columns)));
    }

    @Override
    @SafeVarargs
    public final B groupBy(Func1<T, ?>... columns) {
        return groupBy(true, columns);
    }

    @Override
    @SafeVarargs
    public final B groupBy(boolean option, Func1<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().groupBy(names(columns)));
    }

    @Override
    @SafeVarargs
    public final B asc(Func1<T, ?>... columns) {
        return asc(true, columns);
    }

    @Override
    @SafeVarargs
    public final B asc(boolean option, Func1<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().asc(names(columns)));
    }

    @Override
    @SafeVarargs
    public final B desc(Func1<T, ?>... columns) {
        return desc(true, columns);
    }

    @Override
    @SafeVarargs
    public final B desc(boolean option, Func1<T, ?>... columns) {
        return optionDo(option, () -> columnBuilder().desc(names(columns)));
    }
}
