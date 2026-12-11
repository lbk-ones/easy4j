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
package io.github.lbkones.pure.jdbc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 使用指定数据库的定界符包裹 SQL 标识符，支持限定名称和通配符。实例不可变，可在多个线程中复用。
 * 参数绑定仍由 JDBC 或 SQL 构建层负责。
 */
public final class Wrapper {
    private final char prefix;
    private final char suffix;

    /**
     * 创建直接返回标识符的包装器，适用于不使用定界符的方言。
     */
    public Wrapper() {
        this.prefix = 0;
        this.suffix = 0;
    }

    /**
     * 配置 SQL 标识符的定界符。
     *
     * @param prefix 起始定界符，不能为零字符或点号
     * @param suffix 结束定界符，不能为零字符或点号
     */
    public Wrapper(char prefix, char suffix) {
        if (prefix == 0 || suffix == 0 || prefix == '.' || suffix == '.') {
            throw new IllegalArgumentException("无效的 SQL 标识符定界符");
        }
        this.prefix = prefix;
        this.suffix = suffix;
    }

    /**
     * 读取当前方言的起始定界符。
     *
     * @return 起始定界符，零表示不包裹
     */
    public char getPreWrapQuote() {
        return prefix;
    }

    /**
     * 读取当前方言的结束定界符。
     *
     * @return 结束定界符，零表示不包裹
     */
    public char getSufWrapQuote() {
        return suffix;
    }

    /**
     * 包裹限定名称的各段。已正确包裹的名称和单独的星号保留，未包裹段中的结束符通过重复转义。
     *
     * @param identifier 标识符或以点号分隔的限定名称，可为空
     * @return 包裹后的名称
     * @throws IllegalArgumentException 限定名称含空段、控制字符或包裹格式不完整时抛出
     */
    public String wrap(String identifier) {
        if (identifier == null || prefix == 0 || identifier.isEmpty()) {
            return identifier;
        }
        int length = identifier.length();
        int start = 0;
        StringBuilder result = new StringBuilder(length + 8);
        while (start < length) {
            if (identifier.charAt(start) == prefix) {
                int cursor = start + 1;
                boolean closed = false;
                while (cursor < length) {
                    char character = identifier.charAt(cursor++);
                    if (Character.isISOControl(character)) {
                        throw new IllegalArgumentException("标识符包含控制字符");
                    }
                    if (character == suffix) {
                        if (cursor < length && identifier.charAt(cursor) == suffix) {
                            cursor++;
                        } else {
                            closed = true;
                            break;
                        }
                    }
                }
                if (!closed || cursor < length && identifier.charAt(cursor) != '.') {
                    throw new IllegalArgumentException("标识符的包裹格式无效");
                }
                result.append(identifier, start, cursor);
                start = cursor;
            } else {
                int end = identifier.indexOf('.', start);
                end = end < 0 ? length : end;
                if (end == start) {
                    throw new IllegalArgumentException("限定名称含空段");
                }
                if (end == start + 1 && identifier.charAt(start) == '*') {
                    result.append('*');
                } else {
                    result.append(prefix);
                    for (int index = start; index < end; index++) {
                        char character = identifier.charAt(index);
                        if (Character.isISOControl(character)) {
                            throw new IllegalArgumentException("标识符包含控制字符");
                        }
                        if (character == suffix) {
                            result.append(suffix);
                        }
                        result.append(character);
                    }
                    result.append(suffix);
                }
                start = end;
            }
            if (start < length) {
                result.append('.');
                if (++start == length) {
                    throw new IllegalArgumentException("限定名称含空段");
                }
            }
        }
        return result.toString();
    }

    /**
     * 按源集合的顺序包裹每个标识符。
     *
     * @param identifiers 非空标识符集合，可以包含 null
     * @return 独立结果列表
     */
    public List<String> wrap(Collection<String> identifiers) {
        List<String> result = new ArrayList<>(identifiers.size());
        for (String identifier : identifiers) {
            result.add(wrap(identifier));
        }
        return result;
    }
}
