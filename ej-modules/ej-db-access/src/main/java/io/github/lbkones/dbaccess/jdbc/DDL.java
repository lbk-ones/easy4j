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
package io.github.lbkones.dbaccess.jdbc;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;

import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/**
 * 按方言提供的语法渲染表、列、约束、索引和改表片段。调用方负责定界标识符、
 * 转义字面量及选择数据库能力，渲染器只组合可信片段，不接收连接或执行 SQL。
 * 仅共享只读的模板规则，每次构造使用自己的缓冲区，可由不同建表任务并发调用。
 */
public final class DDL {

    private static final Pattern SLOT = Pattern.compile("\\[([A-Za-z][A-Za-z_0-9]*)]");
    private static final String IDENTITY = "GENERATED ALWAYS AS IDENTITY";

    /**
     * 模板和片段均由调用方传入，无需保留构建状态。
     */
    private DDL() {
    }

    /**
     * 按原有方言的方括号语法一次扫描模板。已登记而未赋值的可选片段被移除，
     * 未登记的名称可能是 SQL Server 标识符，须原样保留。
     *
     * @param template 非空方言模板，允许重复引用同一名称
     * @param fields 可省略的占位符映射，只使用键
     * @param values 模型生成的片段，可以是只读映射
     * @param overrides 方言提供的覆盖值，可为空，不修改模型片段
     * @return 去除模板首尾空白并折叠模板连续空格后的 SQL，替换值内部原样保留
     */
    public static String render(String template, Map<String, String> fields,
                                Map<String, String> values, Map<String, String> overrides) {
        var slots = SLOT.matcher(template);
        var sql = new StringBuilder(template.length());
        int contentEnd = 0;
        boolean space = false;
        for (int i = 0; i < template.length();) {
            char current = template.charAt(i);
            if (current == '[' && slots.region(i, template.length()).lookingAt()) {
                String key = slots.group(1);
                i = slots.end();
                /*
                 * 从源模板读取一次，直接写入结果。默认值和注释中的方括号、反斜杠、
                 * 美元符和首尾空白都属于值本身，不再参与模板匹配或空白整理。
                 */
                String value = overrides == null ? values.get(key) : overrides.getOrDefault(key, values.get(key));
                if (value == null && fields.containsKey(key)) {
                    continue;
                }
                sql.append(value == null ? slots.group() : value);
                space = false;
                contentEnd = sql.length();
                continue;
            }
            i++;
            if ((contentEnd == 0 && current <= ' ') || (current == ' ' && space)) {
                continue;
            }
            sql.append(current);
            space = current == ' ';
            if (current > ' ') {
                contentEnd = sql.length();
            }
        }
        sql.setLength(contentEnd);
        return sql.toString();
    }

    /**
     * 按方言顺序生成可选列约束的占位符，供外部 SPI 继续复用或覆盖。
     *
     * @param names 一项或多项约束名称，均不含方括号
     * @return 以空格分隔的方括号模板
     */
    public static String slots(String... names) {
        return "[" + String.join("] [", names) + "]";
    }

    /**
     * 组合一列的名称、类型、类型修饰和约束，跳过缺省片段。
     *
     * @param fragments 已按方言顺序排列的片段，元素可以为空
     * @return 可直接放入建表或加列语句的定义
     */
    public static String column(String... fragments) {
        var column = new StringJoiner(SP.SPACE);
        for (String fragment : fragments) {
            if (StrUtil.isNotBlank(fragment)) {
                column.add(fragment);
            }
        }
        return column.toString();
    }

    /**
     * 填充类型模板中的长度、成员列表或精度与小数位。先替换数字小数位，
     * 防止枚举成员中恰好出现的占位符被再次展开。
     *
     * @param template 产品类型声明的原始模板，保留无符号等附加修饰符
     * @param argument 长度、总位数或已转义的成员列表
     * @param scale 方言已校验的小数位，无第二个参数时为空
     * @return 可直接用在列定义中的类型表达式
     */
    public static String type(String template, String argument, Integer scale) {
        String declaration = scale == null ? template : template.replace("{1}", scale.toString());
        return declaration.replace("{0}", argument);
    }

    /**
     * 按物理列、表级约束的顺序输出建表主体，保留方言中每行定义前的缩进。
     *
     * @param columns 已经按照方言要求排序的列定义
     * @param constraints 表级约束列表，可以为空
     * @return 以逗号和换行分隔的定义，不含外层括号
     */
    public static String definitions(List<String> columns, List<String> constraints) {
        var body = new StringJoiner(",\n ", SP.SPACE, "").setEmptyValue("");
        columns.forEach(body::add);
        if (constraints != null) {
            constraints.forEach(body::add);
        }
        return body.toString();
    }

    /**
     * 输出带名称的主键、唯一键、检查或自定义约束。
     *
     * @param name 已满足数据库长度限制的约束名
     * @param clause 约束类型或完整的检查、扩展表达式
     * @param columns 有序的已定界键列，检查或自定义表达式传空
     * @return 一条表级约束
     */
    public static String constraint(String name, String clause, List<String> columns) {
        String prefix = "CONSTRAINT " + name + " " + clause;
        return columns == null ? prefix : prefix + " (" + ListTs.join(", ", columns) + ")";
    }

    /**
     * 构造数据库的自增列语法，保留 Oracle 和 PostgreSQL 的成对选项及 DB2 的独立选项。
     *
     * @param start 自增起点，零表示使用默认起点
     * @param increment 自增步长，默认一，输出时至少为一
     * @param db2 是否按 DB2 的逗号分隔规则仅输出非默认选项
     * @return 自增列片段，不附加其他列约束
     */
    public static String identity(int start, int increment, boolean db2) {
        if (start == 0 && increment == 1) {
            return IDENTITY;
        }
        var options = new StringJoiner(db2 ? ", " : SP.SPACE, db2 ? " (" : "(", ")");
        if (!db2 || start != 0) {
            options.add("START WITH " + start);
        }
        if (!db2 || increment != 1) {
            options.add("INCREMENT BY " + Math.max(increment, 1));
        }
        return IDENTITY + options;
    }

    /**
     * 按表达式、存储方式和非空约束的顺序生成计算列片段。
     *
     * @param expression 非空的计算表达式，保留原有空格和嵌套括号
     * @param mode 方言选定的存储方式，空白时省略
     * @param notNull 是否在表达式后声明非空，单独处理非空约束的方言传入 false
     * @return 计算列片段
     */
    public static String generated(String expression, String mode, boolean notNull) {
        return column("generated always as (" + expression + ")", mode, notNull ? "not null" : null);
    }

    /**
     * 渲染独立的表或列注释，内联注释和 SQL Server 扩展属性由各自方言处理。
     *
     * @param table 已定界的完整表名
     * @param column 已定界的列名，表注释传入空值
     * @param literal 已转义且含引号的注释字面量
     * @return 不含结束分号的注释语句
     */
    public static String comment(String table, String column, String literal) {
        String target = column == null ? "TABLE " + table : "COLUMN " + table + SP.DOT + column;
        return "COMMENT ON " + target + " IS " + literal;
    }

    /**
     * 组合建表、附加注释和索引脚本。保留调用方顺序，每条有效语句末尾补齐分号。
     *
     * @param statements 待执行的语句列表，允许空白项
     * @return 换行分隔的脚本，没有有效语句时返回空值
     */
    public static String script(List<String> statements) {
        var script = new StringJoiner(SP.NEWLINE);
        for (String statement : statements) {
            if (StrUtil.isNotBlank(statement)) {
                script.add(StrUtil.addSuffixIfNot(statement.trim(), SP.SEMICOLON));
            }
        }
        return script.length() == 0 ? null : script.toString();
    }
}
