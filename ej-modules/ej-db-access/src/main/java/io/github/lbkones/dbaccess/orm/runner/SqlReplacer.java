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
package io.github.lbkones.dbaccess.orm.runner;

import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import org.postgresql.util.PGobject;

import io.github.lbkones.dbaccess.jdbc.SqlTokens;
import io.github.lbkones.pure.time.DateUtil;

import java.util.Date;
import java.util.List;

/**
 * 将已绑定的 SQL 渲染为日志预览，识别占位符时遵循与命名绑定一致的引号和注释规则。
 * 实例不持有请求参数或共享的可变日期格式化器。预览仅供日志输出。
 *
 * @author bokun.li
 */
public class SqlReplacer {

    /**
     * 一次扫描完成实际问号计数和日志渲染，跳过带引号的问号、注释和 JDBC 双问号。
     *
     * @param sql 已转换为位置参数的语句
     * @param params 与问号顺序对应的参数值
     * @param dialect 日期字面量使用的数据库方言
     * @return 用于日志的 SQL 文本
     * @throws IllegalArgumentException 绑定数量不符或参数类型不支持预览
     */
    public static String replacePlaceholders(String sql, List<Object> params, Dialect dialect) {
        StringBuilder result = new StringBuilder(sql.length());
        int start = 0;
        int index = 0;
        for (int i = 0; i < sql.length();) {
            int end = SqlTokens.skipLiteral(sql, i);
            if (end > i) {
                i = end;
                continue;
            }
            if (sql.charAt(i++) != '?') continue;
            if (i < sql.length() && sql.charAt(i) == '?') {
                i++;
                continue;
            }
            if (index >= params.size()) throw new IllegalArgumentException("参数数量与占位符数量不匹配");
            Object value = Wd.value(params.get(index++));
            result.append(sql, start, i - 1).append(convertParamToString(value, dialect));
            start = i;
        }
        if (index != params.size()) throw new IllegalArgumentException("参数数量与占位符数量不匹配");
        return result.append(sql, start, sql.length()).toString();
    }

    /**
     * 对日志中的字符串进行引号转义，按方言展示日期。
     *
     * @param param 已解包的值，允许为空
     * @param dialectFromUrl 当前方言
     * @return 适合日志输出的字面量
     * @throws IllegalArgumentException 参数类型不支持展示
     */
    private static String convertParamToString(Object param, Dialect dialectFromUrl) {

        if (param == null) {
            return "NULL";
        } else if (param instanceof String) {
            return "'" + param.toString().replace("'", "''") + "'";
        } else if (param instanceof Date) {

            String dateStr = DateUtil.formatDateTime((Date) param);
            return dialectFromUrl.strConvertToDate(dateStr);
        } else if (param instanceof Number || param instanceof Boolean) {
            return param.toString();
        } else if (param instanceof PGobject) {
            String value = ((PGobject) param).getValue();
            if (null != value) {
                return "'" + value.replace("'", "''") + "'";
            }
            return "NULL";
        } else {
            throw new IllegalArgumentException("不支持的参数类型: " + param.getClass());
        }
    }
}
