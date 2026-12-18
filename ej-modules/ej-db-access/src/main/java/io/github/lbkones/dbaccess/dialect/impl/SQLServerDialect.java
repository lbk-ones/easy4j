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
package io.github.lbkones.dbaccess.dialect.impl;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.AbstractDialect;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.dbaccess.dll.SqlServerFieldType;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.jdbc.SqlTokens;

import java.sql.Connection;
import java.util.function.BinaryOperator;
import java.util.regex.Pattern;

/**
 * 处理 SQL Server 的分页查询、列类型识别与 JDBC 元数据反向映射。
 * 实例绑定当前访问借用的连接，按上层配置决定是否关闭连接。
 *
 * @author bokun.li
 * @date 2025/10/13
 */
public class SQLServerDialect extends AbstractDialect {
    private static final String STR_ORDERBY = " order by ";
    private static final Pattern ORDER_BY = Pattern.compile("(?i)order\\s+by\\b");
    private static final Pattern COLUMN_ALIAS = Pattern.compile("(?i)\\s+as\\s+");

    /**
     * 绑定当前查询使用的数据库连接，单独解析类型名称时不访问数据库。
     *
     * @param connection 读取数据库元数据时需要的 JDBC 连接
     */
    public SQLServerDialect(Connection connection) {
        super(connection);
    }

    @Override
    public boolean isLob(String typeName) {
        SqlServerFieldType fromDataType1 = SqlServerFieldType.getFromDataType(typeName);
        return fromDataType1 == SqlServerFieldType.VARCHAR_MAX || fromDataType1 == SqlServerFieldType.NVARCHAR_MAX || fromDataType1 == SqlServerFieldType.TEXT || fromDataType1 == SqlServerFieldType.NTEXT;
    }

    /**
     * 根据 SQL Server 的列类型定义反向推断 Java 类型。
     *
     * @param typeName JDBC 类型名，可附带井号和列宽，也可为空
     * @return 首选 Java 类型，未命中时返回 null
     */
    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        return resolveJavaType(typeName, SqlServerFieldType::getFromDataType);
    }

    @Override
    public boolean isJson(String typeName) {
        return false;
    }

    /**
     * 离线与 ORM 共用的 SQL Server 分页规则。保留旧版 ROW_NUMBER 语法，
     * 未指定排序时沿用 id 降序。跨页查询建议显式指定唯一排序列。
     * 排序表达式含参数时使用 SQL Server 2012 起支持的 OFFSET FETCH，保持绑定顺序。
     */
    public static final PageDialect PAGING = (sql, page) ->
            paginate(sql, page, SQLServerDialect::windowOrder);

    /**
     * 在不读取元数据的情况下分页。保留子类对窗口排序表达式的定制能力。
     *
     * @param sql 未附加分页的查询，建议显式指定稳定的排序
     * @param page 页码从一开始，每页条数应大于零
     * @return SQL Server 的分页查询
     */
    @Override
    public String getPageSql(String sql, Page<?> page) {
        return paginate(sql, page, this::getOrderBy);
    }

    /**
     * 仅将最外层查询的排序移至行号窗口，保留子查询、字符串、标识符及注释中的同名文本。
     *
     * @param sql 未附加分页的查询语句
     * @param page 页码从一开始，每页条数应大于零
     * @param orderRenderer 将原排序列转换为外层窗口可见列的规则
     * @return 分页查询，已有占位符顺序保持不变
     */
    private static String paginate(String sql, Page<?> page, BinaryOperator<String> orderRenderer) {
        sql = PageDialect.prepareQuery(sql, page);
        var order = ORDER_BY.matcher(sql);
        int depth = 0;
        String sort = null;
        for (int i = 0; i < sql.length(); i++) {
            int next = SqlTokens.skipLiteral(sql, i);
            if (next != i) {
                i = next - 1;
                continue;
            }
            char current = sql.charAt(i);
            if (current == '(') {
                depth++;
            } else if (current == ')') {
                depth--;
            } else if (depth == 0 && (current == 'o' || current == 'O')
                    && i > 0 && Character.isWhitespace(sql.charAt(i - 1))
                    && order.region(i, sql.length()).lookingAt()) {
                sort = sql.substring(order.end()).trim();
                /*
                 * 若将绑定值移至 SELECT 列表，它们会先于原有 WHERE 参数出现。
                 * 此时保留整个查询并在末尾追加分页，命名参数和位置参数均不改序。
                 */
                if (sort.indexOf('?') >= 0 || sort.indexOf(':') >= 0) {
                    return PageDialect.OFFSET_FETCH.getPageSql(sql, page);
                }
                sql = sql.substring(0, i);
                break;
            }
        }
        long offset = (page.getPageNo() - 1L) * page.getPageSize();
        String window = SqlTokens.terminateLineComment(orderRenderer.apply(sql, sort));
        String rows = new SQL().SELECT("row_number() over (" + window + ") row_number", "*")
                .FROM("(" + sql + ") aa")
                .toString();
        return new SQL().SELECT("top " + page.getPageSize() + " *")
                .FROM("(" + rows + ") a")
                .WHERE("row_number > " + offset)
                .ORDER_BY("row_number")
                .toString();
    }

    /**
     * 将旧版分页的排序列改写为派生表可见的列名或投影别名。子类可覆盖。
     *
     * @param sql 去掉最外层排序的原查询
     * @param orderBy 排序表达式，可为空
     * @return 带 ORDER BY 关键字的窗口排序表达式
     */
    public String getOrderBy(String sql, String orderBy) {
        return windowOrder(sql, orderBy);
    }

    /**
     * 复用原有的排序列映射规则，移除源表前缀并识别显式投影别名。
     *
     * @param sql 原查询的投影及数据来源
     * @param orderBy 不含 ORDER BY 的排序表达式，为空时沿用 id 降序
     * @return 可放入 ROW_NUMBER 窗口的排序表达式
     */
    private static String windowOrder(String sql, String orderBy) {
        if (StrUtil.isBlank(orderBy)) {
            return STR_ORDERBY + "id desc";
        }
        StringBuilder orderBuffer = new StringBuilder(STR_ORDERBY);
        for (String item : StrUtil.splitFields(orderBy, ',')) {
            String expression = item.trim();
            int separator = expression.indexOf(' ');
            String name = separator < 0 ? expression : expression.substring(0, separator);
            String direction = separator < 0 ? "" : expression.substring(separator);
            if (orderBuffer.length() > STR_ORDERBY.length()) orderBuffer.append(", ");
            orderBuffer.append(projectedColumn(sql, name)).append(direction);
        }
        return orderBuffer.toString();
    }

    /**
     * 只从最外层投影中识别列别名。保留原表前缀参与匹配，并检查标识符边界，
     * 防止联表同名列或 user_id 的后缀被误识别为 id。
     *
     * @param sql 无外层排序的查询
     * @param column 排序列，可带源表限定名
     * @return 显式投影别名，未声明时返回移除表名前缀的列名
     */
    private static String projectedColumn(String sql, String column) {
        var alias = COLUMN_ALIAS.matcher(sql);
        int depth = 0;
        for (int i = 0; i < sql.length(); i++) {
            int next = SqlTokens.skipLiteral(sql, i);
            if (depth == 0 && (i == 0 || !Character.isJavaIdentifierPart(sql.charAt(i - 1)))) {
                if (sql.regionMatches(true, i, "from ", 0, 5)) break;
                if (sql.regionMatches(true, i, column, 0, column.length())
                        && alias.region(i + column.length(), sql.length()).lookingAt()
                        && alias.end() < sql.length()) {
                    int start = alias.end();
                    int end = SqlTokens.skipLiteral(sql, start);
                    if (end == start) {
                        while (end < sql.length() && Character.isJavaIdentifierPart(sql.charAt(end))) end++;
                    }
                    if (end > start) return sql.substring(start, end);
                }
            }
            if (next != i) i = next - 1;
            else if (sql.charAt(i) == '(') depth++;
            else if (sql.charAt(i) == ')') depth--;
        }
        return column.substring(column.lastIndexOf('.') + 1);
    }

    @Override
    public String strConvertToDate(String str) {
        if (StrUtil.isNotBlank(str)) {
            return "CONVERT(datetime, '" + str + "')";
        } else {
            return str;
        }
    }

    @Override
    public String getDefaultDateTime() {
        return "SYSDATETIME()";
    }
}
