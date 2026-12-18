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

/**
 * 为占位符识别、日志和分页提供相同的词法边界。跳过引号和注释中的文本，
 * 为后续子句保留必要的换行。所有扫描状态仅在本次调用中使用。
 */
public final class SqlTokens {

    /**
     * 禁止创建无状态工具的实例。
     */
    private SqlTokens() {
    }

    /**
     * 在拼接后续子句前结束末尾的行注释，避免排序、过滤或分页子句被驱动忽略。
     * 未出现行注释标记的常见语句直接返回，不创建副本或词法对象。
     *
     * @param sql 已有的 SQL 或片段，可为空
     * @return 末尾仍在行注释内时追加换行，其余情况原样返回
     */
    public static String terminateLineComment(String sql) {
        if (sql == null || sql.isEmpty() || sql.endsWith("\n") || sql.endsWith("\r")
                || (sql.indexOf("--") < 0 && sql.indexOf('#') < 0)) {
            return sql;
        }
        for (int i = 0; i < sql.length();) {
            int next = skipLiteral(sql, i);
            if (next == sql.length() && isLineComment(sql, i)) {
                return sql + '\n';
            }
            i = next == i ? i + 1 : next;
        }
        return sql;
    }

    /**
     * 识别标准行注释和 MySQL 的独立井号。保留 SQL Server 临时表名以及
     * PostgreSQL 的井号运算符，避免把其他方言的普通标识符误读为注释。
     *
     * @param sql 当前 SQL 文本
     * @param offset 当前扫描位置，已排除其他引号或注释内部的位置
     * @return 从当前位置起是否属于行注释
     */
    private static boolean isLineComment(String sql, int offset) {
        char first = sql.charAt(offset);
        if (first == '-') return sql.startsWith("--", offset);
        return first == '#' && (offset == 0 || Character.isWhitespace(sql.charAt(offset - 1)))
                && (offset + 1 == sql.length() || Character.isWhitespace(sql.charAt(offset + 1)));
    }

    /**
     * 跳过字符串、定界标识符、注释、PostgreSQL 美元引号以及 Oracle 替代引号文本。
     * 未闭合的片段保留至行尾或文本末尾，语法错误交给驱动报告。
     *
     * @param sql 完整语句或片段
     * @param offset 当前字符位置，必须位于字符串内
     * @return 片段后的首个位置，普通字符返回原位置
     */
    public static int skipLiteral(String sql, int offset) {
        char first = sql.charAt(offset);
        int length = sql.length();
        if (isLineComment(sql, offset)) {
            int i = offset + 1;
            while (i < length && sql.charAt(i) != '\n' && sql.charAt(i) != '\r') i++;
            return i;
        }
        if (first == '/' && sql.startsWith("/*", offset)) {
            int depth = 1;
            for (int i = offset + 2; i < length; i++) {
                if (sql.startsWith("*/", i)) {
                    if (--depth == 0) return i + 2;
                    i++;
                } else if (sql.startsWith("/*", i)) {
                    depth++;
                    i++;
                }
            }
            return length;
        }
        if (first == '$' && (offset == 0 || !Character.isJavaIdentifierPart(sql.charAt(offset - 1)))) {
            int end = offset + 1;
            while (end < length && (Character.isLetterOrDigit(sql.charAt(end)) || sql.charAt(end) == '_')) end++;
            if (end < length && sql.charAt(end) == '$') {
                String tag = sql.substring(offset, end + 1);
                int close = sql.indexOf(tag, end + 1);
                return close < 0 ? length : close + tag.length();
            }
        }
        /*
         * Oracle 的 q 引号允许正文含未成对的单引号。括号使用对应的闭合符，
         * 其他符号则从相同分隔符和单引号组成的结束标记后继续扫描。
         */
        if ((first == 'q' || first == 'Q') && offset + 2 < length && sql.charAt(offset + 1) == '\''
                && (offset == 0 || !Character.isJavaIdentifierPart(sql.charAt(offset - 1)))) {
            char delimiter = sql.charAt(offset + 2);
            char closing = switch (delimiter) {
                case '[' -> ']';
                case '(' -> ')';
                case '<' -> '>';
                case '{' -> '}';
                default -> delimiter;
            };
            int end = sql.indexOf(closing + "'", offset + 3);
            return end < 0 ? length : end + 2;
        }
        if (first != '\'' && first != '"' && first != '`' && first != '[') return offset;
        if (first == '[' && isArrayBracket(sql, offset)) return offset;
        char quote = first == '[' ? ']' : first;
        for (int i = offset + 1; i < length; i++) {
            char current = sql.charAt(i);
            if (current == quote) {
                if (i + 1 == length || sql.charAt(i + 1) != quote) return i + 1;
                i++;
            } else if (current == '\\' && first == '\'' && i + 1 < length) {
                /*
                 * MySQL 与 PostgreSQL 的转义字符串可用反斜线保护引号。
                 * 标准 SQL 中反斜线也可能是字符串的末字符。若后面已没有闭合引号，
                 * 当前单引号必须结束字符串，以免吞掉后续的真实参数。
                 */
                if (sql.charAt(i + 1) == '\'' && sql.indexOf('\'', i + 2) < 0) return i + 2;
                i++;
            }
        }
        return length;
    }

    /**
     * 区分 PostgreSQL 数组构造和下标与 SQL Server 的定界列名。
     * 紧邻列、函数或前一维下标的左方括号按数组处理，ARRAY 关键字后允许留白。
     *
     * @param sql 当前 SQL 文本
     * @param offset 左方括号的位置
     * @return 方括号内部仍需识别参数时返回真
     */
    private static boolean isArrayBracket(String sql, int offset) {
        if (offset == 0) return false;
        char previous = sql.charAt(offset - 1);
        if (Character.isJavaIdentifierPart(previous) || previous == ')' || previous == ']'
                || previous == '"') return true;
        int end = offset;
        while (end > 0 && Character.isWhitespace(sql.charAt(end - 1))) end--;
        int start = end - "array".length();
        return start >= 0 && sql.regionMatches(true, start, "array", 0, 5)
                && (start == 0 || !Character.isJavaIdentifierPart(sql.charAt(start - 1)));
    }
}
