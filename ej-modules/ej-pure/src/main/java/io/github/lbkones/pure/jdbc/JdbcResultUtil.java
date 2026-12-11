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

import org.springframework.util.LinkedCaseInsensitiveMap;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 将 JDBC 结果集转为常用结构，保留 JDBC 驱动返回的值类型。结果集的关闭由调用方负责。
 */
public final class JdbcResultUtil {
    /**
     * 通过静态方法读取结果集。
     */
    private JdbcResultUtil() {
    }

    /**
     * 获取结果集第一行第一列。
     *
     * @param result 非空结果集，游标位于首行前
     * @return 第一列的原始 JDBC 值，无行时返回 null
     * @throws SQLException 读取失败时抛出
     */
    public static Object firstColumn(ResultSet result) throws SQLException {
        return result.next() ? result.getObject(1) : null;
    }

    /**
     * 读取各行，按列顺序保存标签和对应值。列名查询忽略大小写。
     *
     * @param result 非空结果集，游标位于首行前
     * @return 从游标位置起读取的行列表
     * @throws SQLException 读取或定位游标失败时抛出
     */
    public static List<Map<String, Object>> readMaps(ResultSet result) throws SQLException {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (!result.next()) {
            return rows;
        }
        ResultSetMetaData metadata = result.getMetaData();
        String[] columns = new String[metadata.getColumnCount()];
        for (int index = 0; index < columns.length; index++) {
            String label = metadata.getColumnLabel(index + 1);
            columns[index] = label == null || label.isEmpty() ? metadata.getColumnName(index + 1) : label;
        }
        do {
            Map<String, Object> row = new LinkedCaseInsensitiveMap<>(columns.length, Locale.ROOT);
            for (int index = 0; index < columns.length; index++) {
                row.put(columns[index], result.getObject(index + 1));
            }
            rows.add(row);
        } while (result.next());
        return rows;
    }

    /**
     * 以调用方指定的映射方法读取结果集。
     *
     * @param result 非空结果集，游标位于首行前
     * @param reader 非空行映射操作
     * @param <T> 元素类型
     * @return 结果列表
     * @throws SQLException 读取或映射行失败时抛出
     */
    public static <T> List<T> readRows(ResultSet result, RowReader<T> reader) throws SQLException {
        List<T> rows = new ArrayList<>();
        while (result.next()) {
            rows.add(reader.read(result));
        }
        return rows;
    }

    /**
     * 读取当前行，定位下一行由外层方法负责。
     *
     * @param <T> 元素类型
     */
    @FunctionalInterface
    public interface RowReader<T> {
        /**
         * 映射当前行。
         *
         * @param row 非空结果集，已定位至当前行
         * @return 映射结果
         * @throws SQLException JDBC 读取失败时抛出
         */
        T read(ResultSet row) throws SQLException;
    }
}
