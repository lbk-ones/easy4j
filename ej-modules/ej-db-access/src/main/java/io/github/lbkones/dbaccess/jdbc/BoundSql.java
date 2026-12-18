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

import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.pure.collection.ArrayUtil;
import io.github.lbkones.pure.collection.ListTs;
import org.springframework.util.ConcurrentLruCache;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 单次调用的预编译 SQL 及参数，不持有连接。解析缓存仅复用模板中的参数位置，
 * 绑定列表由本次调用独占，可由 ORM 按 SET、WHERE 等子句顺序继续汇总。
 *
 * @param sql 供 JDBC 执行的语句或片段
 * @param args 按占位符顺序排列的参数，允许包含 null
 */
public record BoundSql(String sql, List<Object> args) {

    private static final ConcurrentLruCache<String, List<Parameter>> TEMPLATES =
            new ConcurrentLruCache<>(256, BoundSql::parse);

    /**
     * 描述一个命名参数在原模板中的位置，不缓存请求传入的值。
     *
     * @param start 冒号位置
     * @param end 参数名后的首个位置
     * @param name 不含冒号的参数名
     */
    private record Parameter(int start, int end, String name) {
    }

    /**
     * 判断 Mapper 声明是否需要按名称组织实参。普通位置参数不进入模板缓存。
     *
     * @param sql 非空查询或 SQL 片段
     * @return 存在命名占位符时为真
     * @throws AccessException 在同一段 SQL 中混用两种绑定方式
     */
    public static boolean isNamed(String sql) {
        return sql.indexOf(':') >= 0 && !TEMPLATES.get(sql).isEmpty();
    }

    /**
     * 识别冒号后以字母或下划线开头的名称，忽略字符串、注释、类型转换和赋值操作符。
     *
     * @param sql 原始 SQL 模板
     * @return 按出现位置排序的只读占位符列表
     * @throws AccessException 同时使用 JDBC 问号和命名参数
     */
    private static List<Parameter> parse(String sql) {
        List<Parameter> parameters = ListTs.newArrayList();
        boolean positional = false;
        for (int i = 0; i < sql.length();) {
            int next = SqlTokens.skipLiteral(sql, i);
            if (next > i) {
                i = next;
                continue;
            }
            char current = sql.charAt(i++);
            if (current == '?') {
                if (i < sql.length() && sql.charAt(i) == '?') i++;
                else positional = true;
            }
            if (current != ':' || i == sql.length()) continue;
            if (sql.charAt(i) == ':') {
                i++;
                continue;
            }
            if (!Character.isLetter(sql.charAt(i)) && sql.charAt(i) != '_') continue;
            int start = i - 1;
            while (i < sql.length() && (Character.isLetterOrDigit(sql.charAt(i)) || sql.charAt(i) == '_')) i++;
            parameters.add(new Parameter(start, i, sql.substring(start + 1, i)));
        }
        if (positional && !parameters.isEmpty()) {
            throw new AccessException("同一段 SQL 不可混用命名参数和问号占位符");
        }
        return List.copyOf(parameters);
    }

    /**
     * 将命名参数按出现顺序展开为 JDBC 占位符。重复名称重复绑定，集合或数组用于
     * IN (:ids) 等表达式，二进制数组按单个值绑定。显式 null 有别于缺少键。
     *
     * @param sql 非空语句或片段
     * @param arguments 位置参数序列，或命名模式下唯一的参数 Map
     * @return 新建的绑定结果，不改写原参数容器
     * @throws AccessException 参数缺失、集合为空或同一片段混用绑定方式
     */
    public static BoundSql bind(String sql, Object... arguments) {
        var parameters = sql.indexOf(':') < 0 ? List.<Parameter>of() : TEMPLATES.get(sql);
        if (parameters.isEmpty()) {
            return new BoundSql(sql, arguments == null ? ListTs.newArrayList() : ListTs.asList(arguments));
        }
        if (arguments == null || arguments.length != 1 || !(arguments[0] instanceof Map<?, ?> values)) {
            throw new AccessException("命名参数需要传入一个 Map，首个参数为 :" + parameters.get(0).name());
        }
        List<Object> args = ListTs.newArrayListWithExpectedSize(parameters.size());
        StringBuilder result = new StringBuilder(sql.length());
        int offset = 0;
        for (var parameter : parameters) {
            String name = parameter.name();
            if (!values.containsKey(name)) throw new AccessException("缺少 SQL 命名参数 :" + name);
            result.append(sql, offset, parameter.start());
            Object value = values.get(name);
            int first = args.size();
            if (value instanceof Collection<?> collection) {
                args.addAll(collection);
            } else if (ArrayUtil.isArray(value) && !(value instanceof byte[])) {
                int size = ArrayUtil.length(value);
                for (int i = 0; i < size; i++) args.add(ArrayUtil.get(value, i));
            } else {
                args.add(value);
            }
            if (first == args.size()) throw new AccessException("SQL 命名参数集合不能为空 :" + name);
            for (int i = first; i < args.size(); i++) {
                if (i > first) result.append(", ");
                result.append(Wd.place(args.get(i)));
            }
            offset = parameter.end();
        }
        return new BoundSql(result.append(sql, offset, sql.length()).toString(), args);
    }
}
