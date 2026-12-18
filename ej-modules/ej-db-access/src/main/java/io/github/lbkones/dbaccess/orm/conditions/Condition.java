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
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.jdbc.BoundSql;
import io.github.lbkones.dbaccess.jdbc.SqlTokens;
import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * 保存一个比较或原生 SQL 条件。每次渲染将参数追加到调用方的列表，条件本身可重复使用。
 *
 * @author bokun.li
 */
@Schema(description = "条件")
@Data
public class Condition {

    @Schema(description = "字段名称，驼峰和下划线都支持")
    @JsonProperty("column")
    private String column;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private CompareOperator operator;


    @Schema(description = "字段值，如果是 IN,NOT IN,BETWEEN 查询那么就是集合")
    @JsonProperty("value")
    private Object value;


    @Schema(description = "自定义条件的参数值放这里")
    @JsonProperty("values")
    private Object[] values;

    public Condition() {
    }

    public Condition(String column, CompareOperator operator, Object... value) {
        this.column = column;
        this.operator = operator;
        if (operator == CompareOperator.UNKNOW) {
            this.values = value;
        } else {
            this.value = ListTs.get(value, 0);
        }
    }


    /**
     * 将当前条件转换为 SQL 片段，按占位符顺序追加绑定值。
     *
     * @param argsList 收集本次查询参数的可变列表
     * @param runtimeContext 已设置访问工具及方言的运行上下文
     * @return 可拼接至查询条件的表达式
     */
    public String getSqlSegment(List<Object> argsList, RuntimeContext<?> runtimeContext) {
        AccessUtils accessUtils = runtimeContext.getAccessUtils();
        /*
         * 普通列名只拆分一次表别名。自定义 SQL 可能同时引用多个表或带小数点的常量，
         * 必须保留完整表达式，否则后续前缀处理可能丢失第一列的限定名。
         */
        String column_ = this.getColumn();
        String prefix = null;
        int dotIndex = column_.indexOf(".");
        if (operator != CompareOperator.UNKNOW && dotIndex > 0) {
            prefix = StrUtil.sub(column_, 0, dotIndex);
            column_ = StrUtil.sub(column_, dotIndex + 1, column_.length());
            if (StrUtil.isBlank(column_)) {
                column_ = prefix;
                prefix = null;
            }
        }
        String column = column_;
        if (operator != CompareOperator.UNKNOW) {
            column = accessUtils.sqlNameEscape(accessUtils.fn(column), runtimeContext.getDialect(), false);
        }
        String argNamePrefix = runtimeContext.getArgNamePrefix();
        argNamePrefix = StrUtil.blankToDefault(argNamePrefix, prefix);
        if (StrUtil.isNotBlank(argNamePrefix)) {
            if (column.indexOf(".") <= 0) {
                if (StrUtil.endWith(argNamePrefix, SP.DOT)) {
                    column = argNamePrefix + column;
                } else {
                    column = argNamePrefix + SP.DOT + column;
                }
            }
        }
        if (operator == CompareOperator.UNKNOW) {
            /*
             * 每个原生片段独立绑定，允许 SET、普通条件和 ON 分别使用自己的命名参数。
             * 常见的问号片段直接追加实参，不必创建额外的参数副本。
             */
            if (column.indexOf(':') >= 0) {
                var bound = BoundSql.bind(column, values);
                argsList.addAll(bound.args());
                return SqlTokens.terminateLineComment(bound.sql());
            }
            if (values != null) Collections.addAll(argsList, values);
            return SqlTokens.terminateLineComment(column);
        }
        if (operator == CompareOperator.IS_NULL || operator == CompareOperator.IS_NOT_NULL) {
            return column + " " + operator.getSymbol();
        }
        if (operator == CompareOperator.IN || operator == CompareOperator.NOT_IN) {
            Collection<?> items = value instanceof Collection<?> list ? list : ListTs.asList(value);
            if (items.isEmpty()) {
                /*
                 * 空集合不生成部分数据库拒绝的 IN ()。空排除条件不能单独放开更新或删除。
                 */
                if (operator == CompareOperator.IN) return "1 = 0";
                throw new AccessException("NOT IN 集合不能为空");
            }
            StringBuilder expression = new StringBuilder(column).append(' ').append(operator.getSymbol()).append(" (");
            int index = 0;
            for (Object item : items) {
                if (index++ > 0) expression.append(", ");
                expression.append(Wd.place(item));
                argsList.add(item);
            }
            return expression.append(')').toString();
        }
        if (operator == CompareOperator.BETWEEN && value instanceof Collection<?> list && list.size() == 2) {
            Object first = ListTs.get(list, 0);
            Object second = ListTs.get(list, 1);
            argsList.add(first);
            argsList.add(second);
            return column + " between " + Wd.place(first) + " and " + Wd.place(second);
        }
        if (operator == CompareOperator.DECR_BY || operator == CompareOperator.INCR_BY) {
            /*
             * 增减量是绑定值。旧版序列化的条件可能保存数字字符串，先还原十进制数，
             * 防止驱动按字符类型处理算术表达式。
             */
            Object delta = value instanceof String ? Convert.convert(BigDecimal.class, value) : value;
            argsList.add(delta);
            String symbol = operator == CompareOperator.INCR_BY ? " + " : " - ";
            return column + " = " + column + symbol + "?";
        }
        /*
         * LIKE 的通配符已在构造时确定，渲染时保留原操作符，允许复用同一条件。
         */
        String symbol = switch (operator) {
            case LIKE_LEFT, LIKE_RIGHT -> "like";
            case EMPTY -> "=";
            default -> operator.getSymbol();
        };
        argsList.add(value);
        return column + " " + symbol + " " + Wd.place(value);
    }
}
