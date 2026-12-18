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


import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.orm.RuntimeContext;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;


/**
 * 通过列名和预编译参数构建更新语句的 SET 和 WHERE 子句。
 * 构造器由一次业务调用独占，多线程使用时应各自创建实例。
 */
public class UpdateBuild implements IUpdateBuild {

    IWhereBuild where;


    public UpdateBuild() {
        where = WhereBuild.get();
    }

    @Override
    public String getLast() {
        return where.getLast();
    }

    /**
     * 按列赋值，相同列或表达式的同类操作只保留第一次声明。
     *
     * @param condition 为假时跳过该赋值
     * @param column 待更新的列名
     * @param val 赋给该列的值，允许为空
     * @return 当前更新构造器
     */
    @Override
    public IUpdateBuild set(boolean condition, String column, Object val) {
        if (condition) {
            addAssignment(column, CompareOperator.EQUAL, val);
        }
        return this;
    }

    /**
     * 追加原生赋值片段，相同列或表达式的同类操作只保留第一次声明。
     *
     * @param condition 为假时跳过该赋值
     * @param setSql 受信任的赋值表达式，空白时忽略
     * @param params 位置参数或单个命名参数 Map
     * @return 当前更新构造器
     */
    @Override
    public IUpdateBuild setSql(boolean condition, String setSql, Object... params) {
        if (condition && StrUtil.isNotBlank(setSql)) {
            addAssignment(setSql, CompareOperator.UNKNOW, params);
        }
        return this;
    }

    /**
     * 按列增加数值，相同列或表达式的同类操作只保留第一次声明。
     *
     * @param condition 为假时跳过该赋值
     * @param column 待更新的列名
     * @param val 增加量，按数值类型绑定
     * @return 当前更新构造器
     */
    @Override
    public IUpdateBuild setIncrBy(boolean condition, String column, Number val) {
        if (condition) {
            addAssignment(column, CompareOperator.INCR_BY, val);
        }
        return this;
    }

    /**
     * 按列减少数值，相同列或表达式的同类操作只保留第一次声明。
     *
     * @param condition 为假时跳过该赋值
     * @param column 待更新的列名
     * @param val 减少量，按数值类型绑定
     * @return 当前更新构造器
     */
    @Override
    public IUpdateBuild setDecrBy(boolean condition, String column, Number val) {
        if (condition) {
            addAssignment(column, CompareOperator.DECR_BY, val);
        }
        return this;
    }

    /**
     * 保持 SET 中各项首次出现的顺序。数值增减保留原始 Number，交给 JDBC 绑定，
     * 避免同一列因步长不同而反复生成不同的预编译语句。
     *
     * @param column 列名或完整原生赋值表达式
     * @param operator 更新方式
     * @param values 单个更新值或原生表达式对应的全部参数
     */
    private void addAssignment(String column, CompareOperator operator, Object... values) {
        var assignments = where.getUpdateConditions();
        for (var assignment : assignments) {
            if (assignment.getOperator() == operator && StrUtil.equals(assignment.getColumn(), column)) return;
        }
        assignments.add(new Condition(column, operator, values));
    }

    @Override
    public Optional<IWhereBuild> getWhere() {
        return Optional.of(where);
    }

    @Override
    public Optional<IUpdateBuild> getUpdate() {
        return Optional.of(this);
    }

    @Override
    public List<Condition> getSelectFields() {
        return where.getSelectFields();
    }

    @Override
    public void setSubSql(boolean flag) {
        where.setSubSql(flag);
    }

    @Override
    public IUpdateBuild withLogicOperator(LogicOperator operator) {
        return optionDo(true, () -> where.withLogicOperator(operator));
    }

    @Override
    public LogicOperator getLogicOperator() {
        return where.getLogicOperator();
    }

    @Override
    public IUpdateBuild eq(String column, Object value) {
        return optionDo(true, () -> where.eq(column, value));
    }

    @Override
    public IUpdateBuild eq(boolean option, String column, Object value) {
        return optionDo(option, () -> where.eq(column, value));
    }

    @Override
    public IUpdateBuild ne(String column, Object value) {
        return optionDo(true, () -> where.ne(column, value));
    }

    @Override
    public IUpdateBuild ne(boolean option, String column, Object value) {
        return optionDo(option, () -> where.ne(column, value));
    }

    @Override
    public IUpdateBuild gt(String column, Object value) {
        return optionDo(true, () -> where.gt(column, value));
    }

    @Override
    public IUpdateBuild gt(boolean option, String column, Object value) {
        return optionDo(option, () -> where.gt(column, value));
    }

    @Override
    public IUpdateBuild lt(String column, Object value) {
        return optionDo(true, () -> where.lt(column, value));
    }

    @Override
    public IUpdateBuild lt(boolean option, String column, Object value) {
        return optionDo(option, () -> where.lt(column, value));
    }

    @Override
    public IUpdateBuild gte(String column, Object value) {
        return optionDo(true, () -> where.gte(column, value));
    }

    @Override
    public IUpdateBuild gte(boolean option, String column, Object value) {
        return optionDo(option, () -> where.gte(column, value));
    }

    @Override
    public IUpdateBuild lte(String column, Object value) {
        return optionDo(true, () -> where.lte(column, value));
    }

    @Override
    public IUpdateBuild lte(boolean option, String column, Object value) {
        return optionDo(option, () -> where.lte(column, value));
    }

    @Override
    public IUpdateBuild like(String column, String value) {
        return optionDo(true, () -> where.like(column, value));
    }

    @Override
    public IUpdateBuild like(boolean option, String column, String value) {
        return optionDo(option, () -> where.like(column, value));
    }

    @Override
    public IUpdateBuild likeLeft(String column, String value) {
        return optionDo(true, () -> where.likeLeft(column, value));
    }

    @Override
    public IUpdateBuild likeLeft(boolean option, String column, String value) {
        return optionDo(option, () -> where.likeLeft(column, value));
    }

    @Override
    public IUpdateBuild likeRight(String column, String value) {
        return optionDo(true, () -> where.likeRight(column, value));
    }

    @Override
    public IUpdateBuild likeRight(boolean option, String column, String value) {
        return optionDo(option, () -> where.likeRight(column, value));
    }

    @Override
    public IUpdateBuild notLike(String column, String value) {
        return optionDo(true, () -> where.notLike(column, value));
    }

    @Override
    public IUpdateBuild notLike(boolean option, String column, String value) {
        return optionDo(option, () -> where.notLike(column, value));
    }

    @Override
    public IUpdateBuild in(String column, Collection<?> values) {
        return optionDo(true, () -> where.in(column, values));
    }

    @Override
    public IUpdateBuild in(boolean option, String column, Collection<?> values) {
        return optionDo(option, () -> where.in(column, values));
    }

    @Override
    public IUpdateBuild inArray(String column, Object... values) {
        return optionDo(true, () -> where.inArray(column, values));
    }

    @Override
    public IUpdateBuild inArray(boolean option, String column, Object... values) {
        return optionDo(option, () -> where.inArray(column, values));
    }

    @Override
    public IUpdateBuild notIn(String column, Collection<?> values) {
        return optionDo(true, () -> where.notIn(column, values));
    }

    @Override
    public IUpdateBuild notIn(boolean option, String column, Collection<?> values) {
        return optionDo(option, () -> where.notIn(column, values));
    }

    @Override
    public IUpdateBuild notIn(String column, Object... values) {
        return optionDo(true, () -> where.notIn(column, values));
    }

    @Override
    public IUpdateBuild notIn(boolean option, String column, Object... values) {
        return optionDo(option, () -> where.notIn(column, values));
    }

    @Override
    public IUpdateBuild between(String column, Object value1, Object value2) {
        return optionDo(true, () -> where.between(column, value1, value2));
    }

    @Override
    public IUpdateBuild between(boolean option, String column, Object value1, Object value2) {
        return optionDo(option, () -> where.between(column, value1, value2));
    }

    @Override
    public IUpdateBuild isNull(String column) {
        return optionDo(true, () -> where.isNull(column));
    }

    @Override
    public IUpdateBuild isNull(boolean option, String column) {
        return optionDo(option, () -> where.isNull(column));
    }

    @Override
    public IUpdateBuild isNotNull(String column) {
        return optionDo(true, () -> where.isNotNull(column));
    }

    @Override
    public IUpdateBuild isNotNull(boolean option, String column) {
        return optionDo(option, () -> where.isNotNull(column));
    }

    @Override
    public IUpdateBuild sql(boolean option, String sql, Object... args_) {
        return optionDo(option && StrUtil.isNotBlank(sql), () -> where.sql(sql, args_));
    }

    @Override
    public IUpdateBuild sql(String sql, Object... args_) {
        return optionDo(true, () -> where.sql(sql, args_));
    }

    @Override
    public IUpdateBuild last(String last) {
        return optionDo(true, () -> where.last(last));
    }


    @Override
    public IUpdateBuild select(String... columns) {
        return optionDo(true, () -> where.select(columns));
    }

    @Override
    public IUpdateBuild groupBy(String... column) {
        return optionDo(true, () -> where.groupBy(column));
    }

    @Override
    public IUpdateBuild asc(String... column) {
        return optionDo(true, () -> where.asc(column));
    }

    @Override
    public IUpdateBuild desc(String... column) {
        return optionDo(true, () -> where.desc(column));
    }

    @Override
    public IUpdateBuild having(String column, String value) {
        return optionDo(true, () -> where.having(column, value));
    }

    @Override
    public IUpdateBuild last(boolean option, String last) {
        return optionDo(option, () -> this.last(last));
    }

    @Override
    public IUpdateBuild select(boolean option, String... columns) {
        return optionDo(option, () -> this.select(columns));
    }

    @Override
    public IUpdateBuild groupBy(boolean option, String... column) {
        return optionDo(option, () -> this.groupBy(column));
    }

    @Override
    public IUpdateBuild asc(boolean option, String... column) {
        return optionDo(option, () -> this.asc(column));
    }

    @Override
    public IUpdateBuild desc(boolean option, String... column) {
        return optionDo(option, () -> this.desc(column));
    }

    @Override
    public IUpdateBuild having(boolean option, String column, String value) {
        return optionDo(option, () -> this.having(column, value));
    }

    @Override
    public IUpdateBuild and(IUpdateBuild subBuilder) {
        return optionDo(true, () -> {
            List<IWhere> subBuilders = where.getSubBuilders();
            subBuilder.withLogicOperator(LogicOperator.AND);
            subBuilder.setSubSql(true);
            subBuilders.add(subBuilder);
        });
    }

    @Override
    public IUpdateBuild and(Consumer<IUpdateBuild> subBuilder) {
        return optionDo(true, () -> {
            List<IWhere> subBuilders = where.getSubBuilders();
            IUpdateBuild tifWhereBuild = get();
            tifWhereBuild.withLogicOperator(LogicOperator.AND);
            tifWhereBuild.setSubSql(true);
            subBuilder.accept(tifWhereBuild);
            subBuilders.add(tifWhereBuild);
        });
    }

    @Override
    public IUpdateBuild and(boolean option, IUpdateBuild subBuilder) {
        return optionDo(option, () -> this.and(subBuilder));
    }

    @Override
    public IUpdateBuild and(boolean option, Consumer<IUpdateBuild> subBuilder) {
        return optionDo(option, () -> this.and(subBuilder));
    }

    @Override
    public IUpdateBuild or(IUpdateBuild subBuilder) {
        return optionDo(true, () -> {
            List<IWhere> subBuilders = where.getSubBuilders();
            subBuilder.withLogicOperator(LogicOperator.OR);
            subBuilder.setSubSql(true);
            subBuilders.add(subBuilder);
        });
    }

    @Override
    public IUpdateBuild or(boolean option, IUpdateBuild subBuilder) {
        return optionDo(option, () -> this.or(subBuilder));
    }

    @Override
    public IUpdateBuild or(Consumer<IUpdateBuild> subBuilder) {
        return optionDo(true, () -> {
            List<IWhere> subBuilders = where.getSubBuilders();
            IUpdateBuild tifWhereBuild = get();
            tifWhereBuild.withLogicOperator(LogicOperator.OR);
            tifWhereBuild.setSubSql(true);
            subBuilders.add(tifWhereBuild);
        });
    }

    @Override
    public IUpdateBuild or(boolean option, Consumer<IUpdateBuild> subBuilder) {
        return optionDo(option, () -> this.or(subBuilder));
    }

    @Override
    public IUpdateBuild not(IUpdateBuild subBuilder) {
        return optionDo(true, () -> {
            List<IWhere> subBuilders = where.getSubBuilders();
            subBuilder.withLogicOperator(LogicOperator.NOT);
            subBuilder.setSubSql(true);
            subBuilders.add(subBuilder);
        });
    }

    @Override
    public IUpdateBuild not(boolean option, IUpdateBuild subBuilder) {
        return optionDo(option, () -> this.not(subBuilder));
    }

    @Override
    public IUpdateBuild not(Consumer<IUpdateBuild> subBuilder) {
        return optionDo(true, () -> {
            List<IWhere> subBuilders = where.getSubBuilders();
            IUpdateBuild tifWhereBuild = get();
            tifWhereBuild.withLogicOperator(LogicOperator.NOT);
            tifWhereBuild.setSubSql(true);
            subBuilder.accept(tifWhereBuild);
            subBuilders.add(tifWhereBuild);
        });
    }

    @Override
    public IUpdateBuild not(boolean option, Consumer<IUpdateBuild> subBuilder) {
        return optionDo(option, () -> this.not(subBuilder));
    }

    @Override
    public void clear() {
        where.clear();
    }

    @Override
    public String buildQuery(List<Object> whereArgs, RuntimeContext<?> runtimeContext, boolean skipTail) {
        return where.buildQuery(whereArgs, runtimeContext, skipTail);
    }

    @Override
    public List<String> buildUpdate(List<Object> argList, RuntimeContext<?> context) {
        return where.buildUpdate(argList, context);
    }

    public static UpdateBuild get() {
        return new UpdateBuild();
    }


}
