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
package io.github.lbkones.dbaccess;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.orm.conditions.wd.WdInt;
import io.github.lbkones.dbaccess.orm.handler.DefaultTypeHandler;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 通过可计数的 JDBC 游标验证实体缓存、结果集列标签和逐行转换三者的生命周期。
 * 测试只使用模拟结果集，处理器应保留调用方对游标的所有权。
 */
class BeanPropertyHandlerTest {

    /**
     * 覆盖显式映射、驼峰、布尔前缀、字段转换器和逐行独立的包装值。
     */
    @Getter
    @Setter
    public static class Item {
        @JdbcColumn(name = "row_key")
        private Long id;
        private String displayName;
        private boolean isEnabled;
        @JdbcColumn(typeHandler = UpperCaseHandler.class)
        private String tag;
        private WdInt amount;
    }

    /**
     * 将非空字符列转换为大写，便于验证同一列的转换器会逐行读取当前值。
     */
    public static class UpperCaseHandler extends DefaultTypeHandler {
        /**
         * 使用实际结果集列号读取当前行，空值保持为空。
         *
         * @param rs 当前行
         * @param columnIndex 从一开始的结果集列号
         * @return 当前列转换后的字符串或 null
         * @throws SQLException 读取列失败
         */
        @Override
        public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
            String value = rs.getString(columnIndex);
            return value == null ? null : value.toUpperCase(Locale.ROOT);
        }
    }

    /**
     * 两行共享相同列布局。每个标签只查一次，空标签回退到列名，未映射的列不取值。
     * 逐行断言可防止将第一行的包装值或转换结果误放进实体缓存。
     *
     * @throws SQLException 访问结果集失败
     */
    @Test
    void resolvesColumnsOnceAndReadsIndependentValues() throws SQLException {
        var result = mock(ResultSet.class);
        var metadata = mock(ResultSetMetaData.class);
        when(result.next()).thenReturn(true, true, false);
        when(result.getMetaData()).thenReturn(metadata);
        when(metadata.getColumnCount()).thenReturn(6);
        when(metadata.getColumnLabel(1)).thenReturn("ROW_KEY");
        when(metadata.getColumnLabel(2)).thenReturn("");
        when(metadata.getColumnName(2)).thenReturn("display_name");
        when(metadata.getColumnLabel(3)).thenReturn("IS_ENABLED");
        when(metadata.getColumnLabel(4)).thenReturn("tag");
        when(metadata.getColumnLabel(5)).thenReturn("AMOUNT");
        when(metadata.getColumnLabel(6)).thenReturn("unused");
        when(result.getObject(1)).thenReturn(12L, 34L);
        when(result.getString(2)).thenReturn("first", "second");
        when(result.getBoolean(3)).thenReturn(true, false);
        when(result.getString(4)).thenReturn("value", (String) null);
        when(result.getObject(5)).thenReturn(7, 9);

        var items = new BeanPropertyHandler<>(Item.class).handle(result);
        assertEquals(2, items.size());
        assertEquals(12L, items.get(0).getId());
        assertEquals(34L, items.get(1).getId());
        assertEquals("first", items.get(0).getDisplayName());
        assertEquals("second", items.get(1).getDisplayName());
        assertTrue(items.get(0).isEnabled());
        assertFalse(items.get(1).isEnabled());
        assertEquals("VALUE", items.get(0).getTag());
        assertNull(items.get(1).getTag());
        assertNotSame(items.get(0).getAmount(), items.get(1).getAmount());
        assertEquals(7, items.get(0).getAmount().getValue());
        assertEquals(9, items.get(1).getAmount().getValue());
        verify(result).getMetaData();
        verify(metadata).getColumnCount();
        verify(metadata, times(6)).getColumnLabel(anyInt());
        verify(metadata).getColumnName(2);
        verify(result, never()).getObject(6);
        verify(result, never()).close();
    }

    /**
     * 同一处理器连续读取不同投影时，第二次按新标签匹配。
     * 两列同时指向一个属性时仍按 JDBC 顺序覆盖前值。
     *
     * @throws SQLException 访问结果集失败
     */
    @Test
    void rebuildsProjectionForEachResultSet() throws SQLException {
        var handler = new BeanPropertyHandler<>(Item.class);
        var first = mock(ResultSet.class);
        var metadata = mock(ResultSetMetaData.class);
        when(first.next()).thenReturn(true, false);
        when(first.getMetaData()).thenReturn(metadata);
        when(metadata.getColumnCount()).thenReturn(1);
        when(metadata.getColumnLabel(1)).thenReturn("tag");
        when(first.getString(1)).thenReturn("first");
        assertEquals("FIRST", handler.handle(first).get(0).getTag());

        var second = mock(ResultSet.class);
        var projection = mock(ResultSetMetaData.class);
        when(second.next()).thenReturn(true, false);
        when(second.getMetaData()).thenReturn(projection);
        when(projection.getColumnCount()).thenReturn(2);
        when(projection.getColumnLabel(1)).thenReturn("displayName");
        when(projection.getColumnLabel(2)).thenReturn("display_name");
        when(second.getString(1)).thenReturn("initial");
        when(second.getString(2)).thenReturn("last");
        var item = handler.handle(second).get(0);
        assertEquals("last", item.getDisplayName());
        assertNull(item.getTag());
    }

    /**
     * 空结果集和自定义行处理器均不应被强制读取元数据。默认映射读取元数据失败时，
     * 原始 JDBC 异常仍须交给上层处理，不能被单列容错逻辑吞掉。
     *
     * @throws SQLException 访问结果集失败
     */
    @Test
    void preservesEmptyRowsMetadataErrorsAndSubclassHook() throws SQLException {
        var result = mock(ResultSet.class);
        when(result.next()).thenReturn(false, true, true, false, true);
        var handler = new BeanPropertyHandler<>(Item.class);
        assertTrue(handler.handle(result).isEmpty());
        var custom = new BeanPropertyHandler<>(Item.class) {
            /**
             * 忽略列映射，直接使用第一列作为展示名。
             *
             * @param rs 当前行，不移动游标
             * @return 构造出的自定义结果
             * @throws SQLException 读取第一列失败
             */
            @Override
            protected Item handleRow(ResultSet rs) throws SQLException {
                var item = new Item();
                item.setDisplayName(rs.getString(1));
                return item;
            }
        };
        when(result.getString(1)).thenReturn("first", "last");
        var rows = custom.handle(result);
        assertEquals("first", rows.get(0).getDisplayName());
        assertEquals("last", rows.get(1).getDisplayName());
        verify(result, never()).getMetaData();

        var failure = new SQLException("元数据不可用");
        when(result.getMetaData()).thenThrow(failure);
        assertSame(failure, assertThrows(SQLException.class, () -> handler.handle(result)));
        verify(result, never()).close();
    }
}
