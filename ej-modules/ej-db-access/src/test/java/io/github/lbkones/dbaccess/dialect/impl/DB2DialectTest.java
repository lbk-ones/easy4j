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

import com.alibaba.druid.wall.spi.DB2WallProvider;
import io.github.lbkones.dbaccess.Page;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

/**
 * 复现控制台审计查询进入 Druid 防火墙时的分页解析问题，无需启动数据库。
 */
class DB2DialectTest {

    private static final String AUDIT_QUERY = "select * from sys_sec_audit where TENANT_ID = ?"
            + " order by CREATED_AT desc, EVENT_ID desc";

    private final DB2WallProvider wall = new DB2WallProvider();
    private final DB2Dialect dialect = spy(new DB2Dialect(null));

    /**
     * 审计页按创建时间和事件编号倒序取前一百条，首页应省略零偏移量。
     */
    @Test
    void acceptsFirstAuditPage() {
        String sql = dialect.getPageSql(AUDIT_QUERY, new Page<>(1, 100));
        assertEquals(AUDIT_QUERY + " FETCH FIRST 100 ROWS ONLY", sql);
        assertTrue(wall.check(sql).getViolations().isEmpty());
    }

    /**
     * 验证第二页和偏移量超过整数上限的深页均保留原查询字段、排序和占位符。
     */
    @Test
    void acceptsLaterPagesWithoutIntegerOverflow() {
        doReturn(12).when(dialect).getMajorVersion();
        String sql = dialect.getPageSql(AUDIT_QUERY, new Page<>(2, 100));
        assertEquals(AUDIT_QUERY + " LIMIT 100 OFFSET 100", sql);
        assertTrue(wall.check(sql).getViolations().isEmpty());

        String deep = dialect.getPageSql(AUDIT_QUERY, new Page<>(Integer.MAX_VALUE, 2));
        assertEquals(AUDIT_QUERY + " LIMIT 2 OFFSET 4294967292", deep);
        assertTrue(wall.check(deep).getViolations().isEmpty());
    }

    /**
     * 老版本按行号过滤，第二页从上一页末行的下一行开始。
     */
    @Test
    void acceptsLegacyRowNumberRange() {
        doReturn(10).when(dialect).getMajorVersion();
        String sql = dialect.getPageSql(AUDIT_QUERY, new Page<>(2, 100));
        assertTrue(sql.contains(AUDIT_QUERY));
        assertTrue(sql.endsWith("A.RN BETWEEN 101 AND 200 ORDER BY A.RN"));
        assertTrue(wall.check(sql).getViolations().isEmpty());
    }
}
