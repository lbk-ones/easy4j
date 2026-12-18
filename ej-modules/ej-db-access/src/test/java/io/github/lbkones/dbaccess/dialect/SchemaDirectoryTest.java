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
package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.dbaccess.dialect.impl.OracleDialect;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

/**
 * 验证目录查询的绑定、标识符定界和语句释放。H2 连接由用例持有，
 * 专用视图通过 JDBC 替身检查，不需要外部数据库或管理员权限。
 */
class SchemaDirectoryTest {

    /**
     * 用真实 H2 目录确认投影顺序和过滤条件。单引号是普通目录字符，不能改变查询语义。
     *
     * @throws SQLException 获取或归还测试连接失败
     */
    @Test
    void filtersCatalogAsValueAndPreservesCallerConnection() throws SQLException {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:directory_test");
        try (var connection = source.getConnection()) {
            var dialect = DialectFactory.get(connection);
            String catalog = connection.getCatalog();
            var catalogs = dialect.getCataLogs();
            assertEquals(1, catalogs.size());
            assertEquals(catalog, catalogs.get(0).getTableCat());
            var schemas = dialect.getSchemas(catalog);
            assertEquals(1, schemas.size());
            assertEquals(catalog, schemas.get(0).getTableCat());
            assertEquals("PUBLIC", schemas.get(0).getSchema());
            assertTrue(dialect.getSchemas("other'catalog").isEmpty());
            assertEquals(1, dialect.getSchemas(null).size());
            assertTrue(dialect.getSchemas("null").isEmpty());
            assertFalse(connection.isClosed());
        }
    }

    /**
     * 用 H2 模拟 Oracle 列注释视图，确认所有者与表名作为值绑定，空注释返回空串。
     *
     * @throws SQLException 创建或查询测试视图失败
     */
    @Test
    void restrictsOracleColumnCommentsToTableAndOwner() throws SQLException {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:oracle_comments");
        try (var connection = source.getConnection("SA", ""); var statement = connection.createStatement()) {
            statement.execute("create table ALL_COL_COMMENTS (OWNER varchar, TABLE_NAME varchar, "
                    + "COLUMN_NAME varchar, COMMENTS varchar)");
            statement.execute("insert into ALL_COL_COMMENTS values "
                    + "('SA', 'T''1', 'ID', '编号'), ('SA', 'T''1', 'LABEL', null), "
                    + "('SA', 'T2', 'OTHER', '同用户其他表'), ('APP', 'T''1', 'UNRELATED', '其他用户')");
            var comments = new OracleDialect(connection).getOracleColumnComments("T'1");
            assertEquals(2, comments.size());
            assertEquals("编号", comments.get("ID"));
            assertEquals("", comments.get("LABEL"));
            assertFalse(connection.isClosed());
        }
    }

    /**
     * 验证 Oracle 没有 DBA_USERS 权限时原地回退，两次语句和成功查询的结果集均会关闭。
     *
     * @throws SQLException 模拟驱动初始化失败
     */
    @Test
    void oracleClosesDeniedStatementBeforeRetrying() throws SQLException {
        var connection = mock(Connection.class);
        var metadata = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("Oracle");
        var denied = mock(PreparedStatement.class);
        when(connection.prepareStatement(contains("DBA_USERS"))).thenReturn(denied);
        when(denied.executeQuery()).thenThrow(new SQLException("视图权限不足"));
        var allowed = mock(PreparedStatement.class);
        var rows = mock(ResultSet.class);
        when(connection.prepareStatement(contains("ALL_USERS"))).thenReturn(allowed);
        when(allowed.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, false);
        when(rows.getString(1)).thenReturn("APP");

        var schemas = DialectFactory.get(connection).getSchemas("APP");
        assertEquals(1, schemas.size());
        assertEquals("APP", schemas.get(0).getSchema());
        var order = inOrder(denied, allowed, rows);
        order.verify(denied).setString(1, "APP");
        order.verify(denied).close();
        order.verify(allowed).setString(1, "APP");
        order.verify(rows).close();
        order.verify(allowed).close();
        verify(connection, never()).close();
    }

    /**
     * SQL Server 目录属于限定表名，验证右方括号按标识符规则成对转义。
     *
     * @throws SQLException 模拟驱动初始化失败
     */
    @Test
    void quotesSqlServerCatalogAsIdentifier() throws SQLException {
        var connection = mock(Connection.class);
        var metadata = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("Microsoft SQL Server");
        var statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(contains("[sales]]db].sys.schemas"))).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(mock(ResultSet.class));

        assertTrue(DialectFactory.get(connection).getSchemas("sales]db").isEmpty());
        verify(statement, never()).setString(anyInt(), anyString());
        verify(statement).close();
    }
}
