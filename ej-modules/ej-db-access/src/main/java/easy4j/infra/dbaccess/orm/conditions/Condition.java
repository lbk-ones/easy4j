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
package easy4j.infra.dbaccess.orm.conditions;

import io.github.lbkones.pure.text.StrUtil;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.orm.AccessUtils;
import easy4j.infra.dbaccess.orm.RuntimeContext;
import easy4j.infra.dbaccess.orm.conditions.wd.Wd;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * LogicOperator
 * 条件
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
     * runtimeContext accessUtils 不能为空
     * @param argsList
     * @param runtimeContext
     * @return
     */
    public String getSqlSegment(List<Object> argsList, RuntimeContext<?> runtimeContext) {
        AccessUtils accessUtils = runtimeContext.getAccessUtils();
        // fix: 如果传进来的 列名包含别名 比如 a.xxx = '33' 这种，把别名单独拆出来
        String column_ = this.getColumn();
        String prefix = null;
        int dotIndex = column_.indexOf(".");
        if (dotIndex > 0) {
            prefix = StrUtil.sub(column_, 0, dotIndex);
            column_ = StrUtil.sub(column_, dotIndex + 1, column_.length());
            // 如果是 a. 这种则将a变成字段名称
            if (StrUtil.isBlank(column_)) {
                column_ = prefix;
                prefix = null;
            }
        }
        String column = column_;
        if (!ListTs.asList(CompareOperator.UNKNOW,CompareOperator.DECR_BY,CompareOperator.INCR_BY).contains(operator)) {
            column = accessUtils.sqlNameEscape(accessUtils.fn(column), runtimeContext.getDialect(), false);
        }
        // 给参数加前缀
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
        if (operator == CompareOperator.IS_NULL || operator == CompareOperator.IS_NOT_NULL) {
            return String.format("%s %s", column, operator.getSymbol());
        } else if (operator == CompareOperator.IN || operator == CompareOperator.NOT_IN) {
            if (value instanceof Collection<?> list) {
                String values = list.stream()
                        .map(v -> {
                            argsList.add(v);
                            return Wd.place(v);
                        })
                        .collect(Collectors.joining(SP.COMMA + SP.SPACE));
                return String.format("%s %s (%s)", column, operator.getSymbol(), values);
            } else {
                if (value instanceof CharSequence) {
                    String values = ListTs.asList(value).stream().map(v -> {
                                argsList.add(v);
                                return Wd.place(v);
                            })
                            .collect(Collectors.joining(", "));
                    return String.format("%s %s (%s)", column, operator.getSymbol(), values);
                }
            }
        } else if (operator == CompareOperator.BETWEEN) {
            if (value instanceof Collection<?> list && list.size() == 2) {
                Object v1 = ListTs.get(list, 0);
                Object v2 = ListTs.get(list, 1);
                argsList.add(v1);
                argsList.add(v2);
                return String.format("%s %s %s and %s", column, operator.getSymbol(), Wd.place(v1), Wd.place(v2));
            }
        } else if (operator == CompareOperator.LIKE_LEFT || operator == CompareOperator.LIKE_RIGHT) {
            operator = CompareOperator.LIKE;
        } else if (operator == CompareOperator.UNKNOW) {
            if (values != null && values.length > 0) {
                argsList.addAll(Arrays.asList(values));
            }
            // 不转义 直接返回
            return column;
        } else if (operator == CompareOperator.DECR_BY) {
            // 没有参数
            return String.format(operator.getSymbol(), column, column, value);
        } else if (operator == CompareOperator.INCR_BY) {
            // 没有参数
            return String.format(operator.getSymbol(), column, column, value);
        }
        argsList.add(value);
        return String.format("%s %s %s", column, operator.getSymbol(), Wd.place(value));
    }
}