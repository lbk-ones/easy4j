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
package io.github.lbkones.sauth.config;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.flyway.Easy4jFlywayMigrationStrategy;
import io.github.lbkones.sauth.session.DbSessionStrategy;
import io.github.lbkones.sauth.session.JvmMemorySessionStrategy;
import io.github.lbkones.sauth.session.RedisSessionStrategy;
import io.github.lbkones.pure.system.SysConstant;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;

import static io.github.lbkones.dbaccess.SqlFileEnums.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 从真实 SPI 与 Flyway 策略入口验证迁移顺序。各用例独立分配 H2 内存库，
 * 作用域结束后恢复 Easy4j 环境并关闭自己创建的数据源。
 */
class SauthSchemaMigrationTest {

    /**
     * 在不启动 Web 服务的条件下模拟两个独立应用。第一个库提前创建用户表，第二个库开启 OAuth2，
     * 两个库的第一份迁移脚本都必须能访问所有认证实体，重复迁移不能丢失已有数据。
     */
    @Test
    void preparesAllTablesBeforeFirstMigrationOnEachDataSource() {
        for (int index = 0; index < 2; index++) {
            var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
            try (var application = new GenericApplicationContext()) {
                application.setEnvironment(new MockEnvironment()
                        .withProperty("easy4j.sauth.enabled", "true")
                        .withProperty("easy4j.sauth.server", "true")
                        .withProperty("easy4j.sauth.rbac-enabled", "true")
                        .withProperty("easy4j.sauth.oauth2.server-enabled", Boolean.toString(index == 1)));
                application.getBeanFactory().registerSingleton("dataSource", db);
                application.refresh();
                try (var ignored = Easy4j.useApplicationContext(application)) {
                    if (index == 0) {
                        OrmInternal.initDb(DB_AUTH_USER);
                        assertEquals(1, tableCount(db));
                    }
                    var flyway = Flyway.configure().dataSource(db)
                            .locations("classpath:sauth/schema")
                            .baselineVersion("0").baselineOnMigrate(true).load();
                    var strategy = new Easy4jFlywayMigrationStrategy();
                    strategy.migrate(flyway);
                    strategy.migrate(flyway);
                    assertEquals(index == 1 ? 17 : 16, tableCount(db));
                    assertEquals(1, OrmFactory.getInternal(db, config -> config.setInTransaction(false))
                            .queryMapListBySql("select * from sys_sec_tenant where tenant_id = 9901", false).size());
                }
            } finally {
                db.shutdown();
            }
        }
    }

    /**
     * 同一份 SPI 实例必须按当前应用重新识别服务端、用户加载器、会话存储和 RBAC 开关。
     * Redis 配置缺少 Redis 组件时应回退到数据库，自定义会话策略不应触发默认会话建表。
     */
    @Test
    void selectsOnlyLocallyOwnedTables() {
        var spi = new SauthSqlFileSpi();
        var env = new MockEnvironment();
        try (var ignored = Easy4j.useEnvironment(env)) {
            assertTrue(spi.collect().isEmpty());
            env.setProperty("easy4j.sauth.enabled", "true");
            env.setProperty("easy4j.sauth.session-storage-type", "jvm-memory");
            assertTrue(spi.collect().isEmpty());
            assertInstanceOf(DbSessionStrategy.class, new Config().sessionStrategy());
            env.setProperty("easy4j.sauth.server", "true");
            assertEquals(List.of(DB_AUTH_USER), spi.collect());
            assertInstanceOf(JvmMemorySessionStrategy.class, new Config().sessionStrategy());
            env.setProperty("easy4j.sauth.session-storage-type", "redis");
            assertEquals(List.of(DB_AUTH_USER, DB_AUTH_USER_SESSION), spi.collect());
            env.setProperty("easy4j.redis-enable", "true");
            assertEquals(List.of(DB_AUTH_USER), spi.collect());
            env.setProperty("easy4j.sauth.user-impl-type", "external");
            assertTrue(spi.collect().isEmpty());
            env.setProperty("easy4j.sauth.rbac-enabled", "true");
            assertEquals(List.of(DB_AUTH_RBAC), spi.collect());
        }
        try (var application = new GenericApplicationContext()) {
            env.setProperty("easy4j.sauth.session-storage-type", "db");
            application.setEnvironment(env);
            application.getBeanFactory().registerSingleton("externalSession", new RedisSessionStrategy());
            application.refresh();
            try (var ignored = Easy4j.useApplicationContext(application)) {
                assertEquals(List.of(DB_AUTH_RBAC), spi.collect());
            }
        }
    }

    /**
     * 禁用自动建表时不应获取任何连接。故障发生后不能提前写入成功标记，
     * 修复数据源后再次申请建表应成功，成功后再调用应复用已完成状态。
     *
     * @throws SQLException 模拟连接异常或 H2 获取连接失败
     */
    @Test
    void skipsDisabledInitializationAndRetriesFailedModels() throws SQLException {
        var source = mock(DataSource.class);
        var env = new MockEnvironment().withProperty(SysConstant.DISABLED_DB_AUTO_DDL, "true");
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try (var ignored = Easy4j.useEnvironment(env)) {
            var items = List.of(SqlFileEnums.DB_AUTH_USER);
            OrmInternal.exeAll(source);
            OrmInternal.initDb(source, items);
            verifyNoInteractions(source);
            env.setProperty(SysConstant.DISABLED_DB_AUTO_DDL, "false");
            when(source.getConnection()).thenThrow(new SQLException("首次连接拒绝"))
                    .thenAnswer(invocation -> db.getConnection());
            assertThrows(IllegalStateException.class, () -> OrmInternal.initDb(source, items));
            OrmInternal.initDb(source, items);
            assertEquals(1, tableCount(db));
            clearInvocations(source);
            OrmInternal.initDb(source, items);
            verify(source, never()).getConnection();
        } finally {
            db.shutdown();
        }
    }

    /**
     * 只统计认证表，排除 Flyway 历史记录和其他模块的系统表。
     *
     * @param db 当前用例使用的 H2 数据源
     * @return 认证用户、会话和目录表的总数
     */
    private static int tableCount(DataSource db) {
        return OrmFactory.getInternal(db, config -> config.setInTransaction(false))
                .queryMapListBySql("""
                        select table_name from information_schema.tables
                        where table_schema = 'PUBLIC' and table_name like 'SYS_SEC_%'
                        """, false).size();
    }
}
