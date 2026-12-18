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

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.domain.OperationLogs;
import io.github.lbkones.pure.system.SysConstant;
import javax.sql.DataSource;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 验证启动 DDL 的连接生命周期、日志状态以及失败后的重试。
 */
class OrmInternalTest {

    /**
     * 两个上下文同时存活时，内部 ORM 只复用当前应用的连接池。
     * 离开嵌套作用域后应恢复外层访问对象并继续使用独立的自动提交连接。
     *
     * @throws SQLException 获取或释放 H2 连接失败
     */
    @Test
    void internalOrmFollowsTheBoundApplication() throws SQLException {
        var primary = new TempDataSource("jdbc:h2:mem:orm-primary@sa:");
        var other = new TempDataSource("jdbc:h2:mem:orm-other@sa:");
        try (var first = new GenericApplicationContext(); var second = new GenericApplicationContext()) {
            first.registerBean(DataSource.class, () -> primary);
            second.registerBean(DataSource.class, () -> other);
            /*
             * 隔离建表状态，仅检查当前线程切换应用时取得的数据源与连接。
             */
            first.setEnvironment(new MockEnvironment().withProperty(SysConstant.DISABLED_DB_AUTO_DDL, "true"));
            second.setEnvironment(new MockEnvironment().withProperty(SysConstant.DISABLED_DB_AUTO_DDL, "true"));
            first.refresh();
            second.refresh();
            try (var outer = Easy4j.useApplicationContext(first)) {
                var access = OrmInternal.getNoTransactionOrm();
                try (var inner = Easy4j.useApplicationContext(second)) {
                    var nested = OrmInternal.getNoTransactionOrm();
                    assertNotSame(access, nested);
                    try (var connection = nested.getConnection()) {
                        assertEquals(other.getUrl(), connection.getMetaData().getURL());
                    }
                }
                assertSame(access, OrmInternal.getNoTransactionOrm());
                try (var connection = access.getConnection()) {
                    assertEquals(primary.getUrl(), connection.getMetaData().getURL());
                    assertTrue(connection.getAutoCommit());
                }
            }
        }
    }

    /**
     * 在未配置主库的应用中禁用自动建表，所有入口都应在解析连接前退出。
     *
     * @param output 捕获独立实体入口吞掉并记录的连接错误
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void disabledSkipsAllDatabaseInitialization(CapturedOutput output) {
        var env = new MockEnvironment().withProperty(SysConstant.DISABLED_DB_AUTO_DDL, "true");
        var source = mock(DataSource.class);
        var access = mock(IDBAccess.class);
        try (var ignored = Easy4j.useEnvironment(env)) {
            OrmInternal.autoDDL(OperationLogs.class);
            OrmInternal.initDb(SqlFileEnums.DB_OPERATE_LOG);
            OrmInternal.initDb(source, List.of(SqlFileEnums.DB_LOG));
            OrmInternal.exeAll(source);
            OrmInternal.init(access);
            verifyNoInteractions(source, access);
            assertFalse(output.getAll().contains("实体自动建表失败"));
        }
    }

    /**
     * 验证多份内置脚本共用连接，建表完成后重复调用不会再获取连接。
     *
     * @throws Exception 测试连接或查询失败
     */
    @Test
    void initializesBuiltInTablesUsingOneConnection() throws Exception {
        var dataSource = new TempDataSource("jdbc:h2:mem:orm-internal-startup@sa:");
        IDBAccess dbAccess = mock(IDBAccess.class);
        List<Connection> opened = new ArrayList<>();
        when(dbAccess.getConnection()).thenAnswer(invocation -> {
            Connection connection = dataSource.getConnection();
            opened.add(connection);
            return connection;
        });

        synchronized (OrmInternal.INIT_DB_FILE_PATH) {
            var originalScripts = Set.copyOf(OrmInternal.INIT_DB_FILE_PATH);
            var originalInitialized = Set.copyOf(OrmInternal.INITED_FILE_PATH);
            try (var scope = Easy4j.useEnvironment(new MockEnvironment());
                 var keeper = dataSource.getConnection();
                 var statement = keeper.createStatement()) {
                OrmInternal.INIT_DB_FILE_PATH.clear();
                OrmInternal.INIT_DB_FILE_PATH.addAll(Set.of(SqlFileEnums.DB_LOG, SqlFileEnums.DB_SIMPLE_LOCK));
                OrmInternal.INITED_FILE_PATH.clear();

                OrmInternal.init(dbAccess);
                OrmInternal.init(dbAccess);

                assertEquals(1, opened.size());
                assertTrue(opened.get(0).isClosed());
                try (var tables = statement.executeQuery("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                        + "WHERE TABLE_SCHEMA = 'PUBLIC' AND TABLE_NAME IN ('SYS_LOG_RECORD', 'SYS_LOCK')")) {
                    assertTrue(tables.next());
                    assertEquals(2, tables.getInt(1));
                }
            } finally {
                OrmInternal.INIT_DB_FILE_PATH.clear();
                OrmInternal.INIT_DB_FILE_PATH.addAll(originalScripts);
                OrmInternal.INITED_FILE_PATH.clear();
                OrmInternal.INITED_FILE_PATH.addAll(originalInitialized);
            }
        }
    }

    /**
     * 专用脚本缺失时 openGauss 和 MariaDB 分别使用 PostgreSQL 和 MySQL 脚本，分析库跳过。
     *
     * @throws SQLException 模拟连接配置或执行失败
     */
    @Test
    void selectsCompatibleScriptOnlyWhenSupported() throws SQLException {
        synchronized (OrmInternal.INIT_DB_FILE_PATH) {
            var original = Set.copyOf(OrmInternal.INITED_FILE_PATH);
            try (var scope = Easy4j.useEnvironment(new MockEnvironment())) {
                for (String product : List.of("openGauss", "MariaDB", "Doris", "StarRocks")) {
                    var source = mock(DataSource.class);
                    var connection = mock(Connection.class);
                    var metadata = mock(DatabaseMetaData.class);
                    var statement = mock(Statement.class);
                    when(source.getConnection()).thenReturn(connection);
                    when(connection.getMetaData()).thenReturn(metadata);
                    when(metadata.getDatabaseProductName()).thenReturn(product);
                    when(connection.createStatement()).thenReturn(statement);
                    /*
                     * Spring 的脚本执行器会继续读取后续结果，JDBC 规定 -1 表示没有更多更新计数。
                     */
                    when(statement.getUpdateCount()).thenReturn(-1);

                    OrmInternal.initDb(source, List.of(SqlFileEnums.DB_SIMPLE_LOCK));

                    if ("openGauss".equals(product)) {
                        verify(statement).execute(startsWith("create table sys_lock"));
                    } else if ("MariaDB".equals(product)) {
                        verify(statement).execute(startsWith("create table if not exists sys_lock"));
                    } else {
                        verifyNoInteractions(statement);
                    }
                    verify(connection).close();
                }
            } finally {
                OrmInternal.INITED_FILE_PATH.clear();
                OrmInternal.INITED_FILE_PATH.addAll(original);
            }
        }
    }

    /**
     * 模拟首次 SQL 执行遭遇权限错误，随后恢复连接能力。
     * 同时检查缺失资源、真正失败和重启时已有表的日志与处理结果。
     *
     * @param output 捕获启动阶段输出的日志
     * @throws Exception 测试连接或查询失败
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void reportsMissingScriptsAndRetriesExecutionFailures(CapturedOutput output) throws Exception {
        var dataSource = new TempDataSource("jdbc:h2:mem:orm-internal-retry@sa:");
        IDBAccess dbAccess = mock(IDBAccess.class);
        Connection rejectedConnection = mock(Connection.class);
        Statement rejectedStatement = mock(Statement.class);

        synchronized (OrmInternal.INIT_DB_FILE_PATH) {
            var originalScripts = Set.copyOf(OrmInternal.INIT_DB_FILE_PATH);
            var originalInitialized = Set.copyOf(OrmInternal.INITED_FILE_PATH);
            try (var scope = Easy4j.useEnvironment(new MockEnvironment());
                 var keeper = dataSource.getConnection();
                 var statement = keeper.createStatement()) {
                when(rejectedConnection.getMetaData()).thenReturn(keeper.getMetaData());
                when(rejectedConnection.createStatement()).thenReturn(rejectedStatement);
                when(rejectedStatement.execute(anyString())).thenThrow(new SQLException("模拟建表权限不足", "42501"));
                when(dbAccess.getConnection()).thenReturn(rejectedConnection).thenAnswer(invocation -> dataSource.getConnection());
                OrmInternal.INIT_DB_FILE_PATH.clear();
                OrmInternal.INIT_DB_FILE_PATH.add(SqlFileEnums.DB_SIMPLE_LOCK);
                OrmInternal.INITED_FILE_PATH.clear();

                OrmInternal.init(dbAccess);

                assertFalse(OrmInternal.INITED_FILE_PATH.contains(SqlFileEnums.DB_SIMPLE_LOCK));
                assertTrue(output.getAll().contains("database initialization failed for script db/simplelock/h2.sql"));
                assertTrue(output.getAll().contains("模拟建表权限不足"));
                verify(rejectedConnection).close();

                OrmInternal.INIT_DB_FILE_PATH.add(SqlFileEnums.DB_FENCE);
                OrmInternal.init(dbAccess);

                assertTrue(OrmInternal.INITED_FILE_PATH.contains(SqlFileEnums.DB_SIMPLE_LOCK));
                assertTrue(output.getAll().contains("skipped database initialization, SQL script not found: db/fence/h2.sql"));
                assertFalse(output.getAll().contains("the db/fence/h2.sql db initialization succeeded"));
                try (var rows = statement.executeQuery("SELECT COUNT(*) FROM SYS_LOCK")) {
                    assertTrue(rows.next());
                    assertEquals(0, rows.getInt(1));
                }

                OrmInternal.INITED_FILE_PATH.remove(SqlFileEnums.DB_SIMPLE_LOCK);
                OrmInternal.init(dbAccess);

                assertTrue(OrmInternal.INITED_FILE_PATH.contains(SqlFileEnums.DB_SIMPLE_LOCK));
                assertTrue(output.getAll().contains("database object already exists for script db/simplelock/h2.sql"));
            } finally {
                OrmInternal.INIT_DB_FILE_PATH.clear();
                OrmInternal.INIT_DB_FILE_PATH.addAll(originalScripts);
                OrmInternal.INITED_FILE_PATH.clear();
                OrmInternal.INITED_FILE_PATH.addAll(originalInitialized);
            }
        }
    }
}
