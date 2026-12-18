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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 将词法边界与参数绑定一起校验。每条测试语句只在内存中处理，
 * 保证注释和引号不改变有效参数的名称、数量及绑定顺序。
 */
class SqlTokensTest {

    /**
     * 数组元素和下标内可以有参数，SQL Server 定界标识符中的冒号则属于列名。
     */
    @Test
    void distinguishesArrayParametersFromQuotedNames() {
        String sql = "select ARRAY[:ids], ARRAY [:id], arr[:idx], [field:ignored], [t].[x]]:ignored]";
        var bound = BoundSql.bind(sql, Map.of("ids", List.of(3, 4), "id", 5, "idx", 2));
        assertEquals("select ARRAY[?, ?], ARRAY [?], arr[?], [field:ignored], [t].[x]]:ignored]", bound.sql());
        assertEquals(List.of(3, 4, 5, 2), bound.args());
    }

    /**
     * Oracle 替代引号和 PostgreSQL 美元引号内允许普通单引号和看似参数的正文。
     *
     * @param literal 省略参数替换的完整字符串字面量
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "q'[O'Brien :ignored ?]'",
            "Q'{O'Brien :ignored ?}'",
            "q'~O'Brien :ignored ?~'",
            "$text$O'Brien :ignored ?$text$",
            "E'it\\'s :ignored ?'"
    })
    void skipsQuotedBody(String literal) {
        var bound = BoundSql.bind("select " + literal + ", :id", Map.of("id", 7));
        assertEquals("select " + literal + ", ?", bound.sql());
        assertEquals(List.of(7), bound.args());
    }

    /**
     * 字符串末尾的反斜线只代表一个普通字符时，后续占位符仍需解析。
     */
    @Test
    void bindsAfterLiteralBackslash() {
        var bound = BoundSql.bind("select '\\' as path, :id", Map.of("id", 3));
        assertEquals("select '\\' as path, ?", bound.sql());
        assertEquals(List.of(3), bound.args());
    }

    /**
     * 独立的井号标识 MySQL 行注释。同一符号作为临时表名前缀或 JSON 操作符时不能截断查询。
     */
    @Test
    void recognizesHashCommentWithoutHidingIdentifiersOrOperators() {
        String sql = "select payload #>> :path from #items # :ignored\nwhere id = :id";
        var bound = BoundSql.bind(sql, Map.of("path", "{label}", "id", 7));
        assertEquals("select payload #>> ? from #items # :ignored\nwhere id = ?", bound.sql());
        assertEquals(List.of("{label}", 7), bound.args());
    }

    /**
     * 只有未结束的末行注释需要补换行，已有换行、字符串或块注释中的标记保持原文。
     */
    @Test
    void terminatesOnlyUnclosedLineComments() {
        assertEquals("select 1 -- tail\n", SqlTokens.terminateLineComment("select 1 -- tail"));
        assertEquals("select 1 # tail\n", SqlTokens.terminateLineComment("select 1 # tail"));
        for (String sql : List.of("select 1", "select '--'", "select [--]", "select 1 -- x\r\n",
                "select 1 /* nested /* -- */ # ignored */", "select $$ -- $$", "select * from #temp")) {
            assertSame(sql, SqlTokens.terminateLineComment(sql));
        }
        assertNull(SqlTokens.terminateLineComment(null));
    }
}
