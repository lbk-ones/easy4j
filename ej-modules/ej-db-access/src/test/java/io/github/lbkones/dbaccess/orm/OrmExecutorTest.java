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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.dbaccess.orm.runner.Executor;
import io.github.lbkones.dbaccess.orm.runner.ExecutorUtil;
import io.github.lbkones.dbaccess.orm.runner.StatementUtils;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.ParameterMetaData;
import java.sql.Types;
import java.util.Collections;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 模拟驱动的特殊返回码和恢复失败场景。连接由调用者持有，执行器只负责语句和自建事务。
 */
class OrmExecutorTest {

    /**
     * 批次末尾只有一行，不能重复计数。驱动未提供精确行数时按一条成功命令计数。
     *
     * @throws SQLException 模拟 JDBC 调用失败
     */
    @Test
    void countAndPreserveCallerTransaction() throws SQLException {
        var connection = mock(Connection.class);
        var statement = mock(PreparedStatement.class);
        when(connection.prepareStatement("update")).thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[]{Statement.SUCCESS_NO_INFO, 1}, new int[]{1});
        Executor bind = ps -> ps.setInt(1, 1);
        var result = ExecutorUtil.executeBatchWithTransaction(connection, "update",
                new Executor[]{bind, bind, bind}, 2, null);
        assertEquals(3, result.getEffectRows());
        verify(connection, never()).commit();
        verify(connection, never()).rollback();
        verify(connection, never()).setAutoCommit(anyBoolean());
        result.getStatement().close();
    }

    /**
     * 驱动仅报告失败标记且回滚也失败时保留原异常，不允许切回自动提交隐式提交残余写入。
     *
     * @throws SQLException 配置或验证模拟驱动失败
     */
    @Test
    void rollbackFailureDoesNotCommit() throws SQLException {
        var connection = mock(Connection.class);
        var statement = mock(PreparedStatement.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement("insert")).thenReturn(statement);
        when(statement.executeBatch()).thenReturn(new int[]{Statement.EXECUTE_FAILED});
        var rollback = new SQLException("rollback");
        doThrow(rollback).when(connection).rollback();
        var error = assertThrows(SQLException.class, () -> ExecutorUtil.executeBatchWithTransaction(
                connection, "insert", new Executor[]{ps -> ps.setInt(1, 1)}, 1, null));
        assertSame(rollback, error.getSuppressed()[0]);
        verify(connection, never()).setAutoCommit(true);
        verify(statement).close();
    }

    /**
     * 绑定参数时抛出的非 JDBC 异常也必须关闭语句，原异常不能被二次关闭异常覆盖。
     *
     * @throws SQLException 配置或验证模拟驱动失败
     */
    @Test
    void closeOnBindingFailure() throws SQLException {
        var connection = mock(Connection.class);
        var statement = mock(PreparedStatement.class);
        when(connection.prepareStatement("query")).thenReturn(statement);
        var failure = new IllegalArgumentException("binding");
        doThrow(new SQLException("close")).when(statement).close();
        var thrown = assertThrows(IllegalArgumentException.class,
                () -> ExecutorUtil.executeQuery(connection, "query", ps -> { throw failure; }));
        assertSame(failure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        verify(statement).close();
    }
    /**
     * 同一语句的空值列只需获取一次 JDBC 元数据，绑定空值后不得再调用 setObject 覆盖类型。
     *
     * @throws SQLException 模拟语句配置失败
     */
    @Test
    void typedNullIsBoundExactlyOnce() throws SQLException {
        var statement = mock(PreparedStatement.class);
        var metadata = mock(ParameterMetaData.class);
        when(statement.getParameterMetaData()).thenReturn(metadata);
        when(metadata.getParameterType(1)).thenReturn(Types.INTEGER);
        var types = new HashMap<Integer, Integer>();
        for (int row = 0; row < 3; row++) {
            StatementUtils.fillParams(null, statement, Collections.singletonList(null), types);
        }
        verify(statement).getParameterMetaData();
        verify(statement, times(3)).setNull(1, Types.INTEGER);
        verify(statement, never()).setObject(eq(1), isNull());
    }
}
