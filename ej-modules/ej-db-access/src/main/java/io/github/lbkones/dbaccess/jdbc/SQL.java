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

import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.pure.text.StrUtil;

import java.util.function.Consumer;

/**
 * 按子句组织 JDBC 语句，供 ORM 和原生查询共同使用。每次构建创建独立实例，
 * 不跨线程共享，不持有连接、参数值或执行状态。重复渲染不会改变构造器。
 * 传入的列、表和表达式必须由开发者控制，业务值使用问号或命名参数绑定。
 */
public final class SQL {

    private String command;
    private String target;
    private StringBuilder fields;
    private StringBuilder sources;
    private StringBuilder joins;
    private StringBuilder predicates;
    private StringBuilder grouping;
    private StringBuilder having;
    private StringBuilder ordering;
    private StringBuilder values;
    private StringBuilder output;
    private String insertQuery;
    private String tail;
    private boolean distinct;
    private boolean multiRow;
    private boolean nextRow;
    private boolean nextOr;
    private boolean combinedWhere;
    private boolean combinedHaving;

    /**
     * 在已生成的查询、方言片段或条件表达式之后继续追加子句。
     *
     * @param prefix 已有 SQL，空字符串表示只构建后续片段
     * @return 独立的可变构造器
     */
    public static SQL of(String prefix) {
        return new SQL().start("", prefix);
    }

    /**
     * 确定主语句类型。多次调用 SELECT 时累积字段，禁止把不同类型的语句混在一起。
     *
     * @param keyword 主语句关键字，空串表示自定义前缀
     * @param table 目标表或自定义前缀，普通查询时为空
     * @return 当前构造器
     * @throws IllegalStateException 重复指定不同的主语句
     */
    private SQL start(String keyword, String table) {
        if (command != null && !(command.equals("select") && command.equals(keyword))) {
            throw new IllegalStateException("一条 SQL 只能指定一种主语句");
        }
        command = keyword;
        target = SqlTokens.terminateLineComment(table);
        return this;
    }

    /**
     * 按需分配子句缓冲区。空白片段通常意味着调用方遗漏列或条件，拒绝静默丢弃。
     *
     * @param buffer 已有子句，第一次添加时为空
     * @param separator 同一子句内相邻片段的分隔符
     * @param parts 按出现顺序追加的非空表达式
     * @return 追加后的子句缓冲区
     * @throws IllegalArgumentException 表达式为空白
     */
    private static StringBuilder add(StringBuilder buffer, String separator, String... parts) {
        if (parts == null || parts.length == 0) {
            throw new IllegalArgumentException("SQL 子句缺少表达式");
        }
        if (buffer == null) buffer = new StringBuilder();
        for (String part : parts) {
            if (StrUtil.isBlank(part)) throw new IllegalArgumentException("SQL 表达式不能为空");
            if (!buffer.isEmpty()) buffer.append(separator);
            buffer.append(SqlTokens.terminateLineComment(part));
        }
        return buffer;
    }

    /**
     * 追加查询列，允许分次声明。
     *
     * @param columns 列、别名或聚合表达式
     * @return 当前构造器
     */
    public SQL SELECT(String... columns) {
        start("select", null);
        fields = add(fields, ", ", columns);
        return this;
    }

    /**
     * 对全部投影列的组合去重。
     *
     * @param columns 查询列或表达式
     * @return 当前构造器
     */
    public SQL SELECT_DISTINCT(String... columns) {
        distinct = true;
        return SELECT(columns);
    }

    /**
     * 声明查询来源，允许包含别名和带括号的子查询。
     *
     * @param tables 已定界的表名或表表达式
     * @return 当前构造器
     */
    public SQL FROM(String... tables) {
        sources = add(sources, ", ", tables);
        return this;
    }

    /**
     * 按调用顺序加入完整连接片段，保留不同连接类型的先后顺序。
     *
     * @param clause 包含连接关键字、表和 ON 条件的片段
     * @return 当前构造器
     */
    public SQL JOIN_CLAUSE(String clause) {
        joins = add(joins, " ", clause);
        return this;
    }

    /**
     * 检查每个连接都提供了目标表，再将同类连接按顺序加入查询。
     *
     * @param keyword 连接类型和后缀空格
     * @param tables 表名和连接条件
     * @return 当前构造器
     * @throws IllegalArgumentException 缺少连接表
     */
    private SQL join(String keyword, String[] tables) {
        if (tables == null || tables.length == 0) throw new IllegalArgumentException("缺少连接表");
        for (String table : tables) {
            if (StrUtil.isBlank(table)) throw new IllegalArgumentException("连接表不能为空");
            JOIN_CLAUSE(keyword + table);
        }
        return this;
    }

    /**
     * 追加普通连接。
     *
     * @param tables 表名及对应的 ON 表达式
     * @return 当前构造器
     */
    public SQL JOIN(String... tables) {
        return join("join ", tables);
    }

    /**
     * 追加内连接。
     *
     * @param tables 表名及对应的 ON 表达式
     * @return 当前构造器
     */
    public SQL INNER_JOIN(String... tables) {
        return join("inner join ", tables);
    }

    /**
     * 追加左外连接。
     *
     * @param tables 表名及对应的 ON 表达式
     * @return 当前构造器
     */
    public SQL LEFT_OUTER_JOIN(String... tables) {
        return join("left outer join ", tables);
    }

    /**
     * 追加右外连接。
     *
     * @param tables 表名及对应的 ON 表达式
     * @return 当前构造器
     */
    public SQL RIGHT_OUTER_JOIN(String... tables) {
        return join("right outer join ", tables);
    }

    /**
     * 追加外连接。
     *
     * @param tables 表名及对应的 ON 表达式
     * @return 当前构造器
     */
    public SQL OUTER_JOIN(String... tables) {
        return join("outer join ", tables);
    }

    /**
     * 指定更新操作的目标表。
     *
     * @param table 已按方言定界的表名
     * @return 当前构造器
     */
    public SQL UPDATE(String table) {
        return start("update", table);
    }

    /**
     * 指定插入操作的目标表。
     *
     * @param table 已按方言定界的表名
     * @return 当前构造器
     */
    public SQL INSERT_INTO(String table) {
        return start("insert into", table);
    }

    /**
     * 指定删除操作的目标表。
     *
     * @param table 已按方言定界的表名
     * @return 当前构造器
     */
    public SQL DELETE_FROM(String table) {
        return start("delete from", table);
    }

    /**
     * 指定截断表操作的目标表。
     *
     * @param table 已按方言定界的表名
     * @return 当前构造器
     */
    public SQL TRUNCATE_TABLE(String table) {
        return start("truncate table", table);
    }

    /**
     * 追加更新赋值表达式。
     *
     * @param expressions 一个或多个 SQL 表达式
     * @return 当前构造器
     */
    public SQL SET(String... expressions) {
        fields = add(fields, ", ", expressions);
        return this;
    }

    /**
     * 追加插入列，顺序与每行的值一一对应。
     *
     * @param expressions 一个或多个 SQL 表达式
     * @return 当前构造器
     */
    public SQL INTO_COLUMNS(String... expressions) {
        fields = add(fields, ", ", expressions);
        return this;
    }

    /**
     * 追加 SQL Server 写入后返回的列。
     *
     * @param expressions 一个或多个 SQL 表达式
     * @return 当前构造器
     */
    public SQL OUTPUT(String... expressions) {
        output = add(output, ", ", expressions);
        return this;
    }

    /**
     * 追加分组列。
     *
     * @param expressions 一个或多个 SQL 表达式
     * @return 当前构造器
     */
    public SQL GROUP_BY(String... expressions) {
        grouping = add(grouping, ", ", expressions);
        return this;
    }

    /**
     * 追加排序列及方向。
     *
     * @param expressions 一个或多个 SQL 表达式
     * @return 当前构造器
     */
    public SQL ORDER_BY(String... expressions) {
        ordering = add(ordering, ", ", expressions);
        return this;
    }

    /**
     * 为单行写入同时追加列和值。
     *
     * @param column 插入列
     * @param expression 对应占位符或固定表达式
     * @return 当前构造器
     */
    public SQL VALUES(String column, String expression) {
        if (multiRow) throw new IllegalStateException("多行写入只需在首行指定列，后续请使用 INTO_VALUES");
        return INTO_COLUMNS(column).INTO_VALUES(expression);
    }

    /**
     * 按列序追加当前行的占位符。多行之间通过 ADD_ROW 切换。
     *
     * @param expressions 占位符或数据库表达式
     * @return 当前构造器
     */
    public SQL INTO_VALUES(String... expressions) {
        /*
         * 后续行直接写入同一缓冲区，只有首列使用换行分隔符，避免为每行临时创建缓冲区。
         */
        if (expressions == null || expressions.length == 0) throw new IllegalArgumentException("缺少插入值");
        if (values == null) values = new StringBuilder();
        for (String expression : expressions) {
            if (StrUtil.isBlank(expression)) throw new IllegalArgumentException("插入值表达式不能为空");
            if (!values.isEmpty()) values.append(nextRow ? "), (" : ", ");
            values.append(SqlTokens.terminateLineComment(expression));
            nextRow = false;
        }
        return this;
    }

    /**
     * 标记下一次传入的值属于新行，首行之前调用不产生空行。
     *
     * @return 当前构造器
     */
    public SQL ADD_ROW() {
        nextRow = values != null;
        multiRow = nextRow;
        return this;
    }

    /**
     * 使用查询结果作为插入来源，适用于 Oracle 多行写入。
     *
     * @param query 已完整构造的查询
     * @return 当前构造器
     */
    public SQL INSERT_SELECT(String query) {
        if (StrUtil.isBlank(query)) throw new IllegalArgumentException("插入来源查询不能为空");
        insertQuery = SqlTokens.terminateLineComment(query);
        return this;
    }

    /**
     * 与已有 WHERE 条件按 AND 组合，调用 OR 后改用 OR 连接下一组。
     *
     * @param conditions 不含 WHERE 的条件表达式
     * @return 当前构造器
     */
    public SQL WHERE(String... conditions) {
        if (conditions == null || conditions.length == 0) throw new IllegalArgumentException("缺少条件表达式");
        boolean multiple = predicates != null || conditions.length > 1;
        predicates = conditions(predicates, combinedWhere, conditions);
        combinedWhere = multiple;
        return this;
    }

    /**
     * 追加聚合过滤，连接规则与 WHERE 一致。
     *
     * @param conditions 不含 HAVING 的条件表达式
     * @return 当前构造器
     */
    public SQL HAVING(String... conditions) {
        if (conditions == null || conditions.length == 0) throw new IllegalArgumentException("缺少条件表达式");
        boolean multiple = having != null || conditions.length > 1;
        having = conditions(having, combinedHaving, conditions);
        combinedHaving = multiple;
        return this;
    }

    /**
     * 下一组 WHERE 或 HAVING 条件使用逻辑或。
     *
     * @return 当前构造器
     */
    public SQL OR() {
        nextOr = true;
        return this;
    }

    /**
     * 恢复使用逻辑与。
     *
     * @return 当前构造器
     */
    public SQL AND() {
        nextOr = false;
        return this;
    }

    /**
     * 连接当前条件组，组内多个条件按 AND 连接。
     *
     * @param buffer 已有条件，可为空
     * @param combined 已有条件是否按表达式分别加过括号
     * @param parts 当前条件组
     * @return 追加后的条件
     */
    private StringBuilder conditions(StringBuilder buffer, boolean combined, String[] parts) {
        boolean useOr = nextOr;
        nextOr = false;
        if (buffer == null && parts.length <= 1) return add(null, " and ", parts);
        /*
         * 只有组合多个表达式时才补括号。避免片段自带的 OR 改变后续过滤的优先级。
         */
        if (buffer == null) {
            buffer = new StringBuilder();
        } else if (!combined) {
            buffer.insert(0, '(').append(')');
        }
        for (String part : parts) {
            if (StrUtil.isBlank(part)) throw new IllegalArgumentException("SQL 条件不能为空");
            if (!buffer.isEmpty()) buffer.append(useOr ? " or " : " and ");
            buffer.append('(').append(SqlTokens.terminateLineComment(part)).append(')');
            useOr = false;
        }
        return buffer;
    }

    /**
     * 接入 ORM 条件构造器的返回值。仅包含分组或排序时无需 WHERE。
     *
     * @param fragment 可为空的条件及后续子句
     * @return 当前构造器
     */
    public SQL CONDITIONS(String fragment) {
        if (StrUtil.isBlank(fragment)) return this;
        String trimmed = fragment.stripLeading();
        if (StrUtil.startWithIgnoreCase(trimmed, "order by ")
                || StrUtil.startWithIgnoreCase(trimmed, "group by ")
                || StrUtil.startWithIgnoreCase(trimmed, "having ")) {
            return LAST(trimmed);
        }
        return WHERE(trimmed);
    }

    /**
     * 在标准子句之后追加受信任的方言片段。
     *
     * @param fragment 可选的末尾片段，空白时跳过
     * @return 当前构造器
     */
    public SQL LAST(String fragment) {
        if (StrUtil.isNotBlank(fragment)) {
            tail = tail == null ? fragment : SqlTokens.terminateLineComment(tail) + " " + fragment;
        }
        return this;
    }

    /**
     * 按业务条件选择是否执行一组构造步骤。
     *
     * @param condition 为真时执行
     * @param action 对当前实例的构造操作
     * @return 当前构造器
     */
    public SQL applyIf(boolean condition, Consumer<SQL> action) {
        if (condition) action.accept(this);
        return this;
    }

    /**
     * 将当前语句交给分页方言，无需创建或传递连接。
     *
     * @param dialect 目标数据库的分页规则
     * @param page 页码和每页条数
     * @return 当前语句的分页副本，不改变后续渲染
     */
    public String page(PageDialect dialect, Page<?> page) {
        return dialect.getPageSql(toString(), page);
    }

    /**
     * 按数据库语法顺序输出语句，未提供的子句不生成关键字。
     *
     * @return 带占位符的 SQL
     * @throws IllegalStateException 写入方式冲突、缺少目标表或赋值
     */
    @Override
    public String toString() {
        StringBuilder sql = new StringBuilder(96);
        if (command != null && !command.isEmpty()) {
            sql.append(command).append(' ');
            if ("select".equals(command)) {
                if (distinct) sql.append("distinct ");
                sql.append(fields);
                if (sources != null) sql.append(" from ").append(sources);
            } else {
                if (StrUtil.isBlank(target)) throw new IllegalStateException("缺少目标表");
                sql.append(target);
                if ("update".equals(command)) {
                    if (fields == null) throw new IllegalStateException("更新缺少 SET 字段");
                    sql.append(" set ").append(fields);
                } else if ("insert into".equals(command)) {
                    if ((values == null) == (insertQuery == null)) {
                        throw new IllegalStateException("插入必须指定一种数据来源");
                    }
                    if (fields != null) sql.append(" (").append(fields).append(')');
                    if (output != null) sql.append(" output ").append(output);
                    if (values != null) sql.append(" values (").append(values).append(')');
                    else sql.append(' ').append(insertQuery);
                }
            }
        } else if (target != null) {
            sql.append(target);
        }
        if (joins != null) sql.append(' ').append(joins);
        if (predicates != null) sql.append(" where ").append(predicates);
        if (grouping != null) sql.append(" group by ").append(grouping);
        if (having != null) sql.append(" having ").append(having);
        if (ordering != null) sql.append(" order by ").append(ordering);
        if (tail != null) sql.append(' ').append(tail);
        return SqlTokens.terminateLineComment(sql.toString().strip());
    }
}
