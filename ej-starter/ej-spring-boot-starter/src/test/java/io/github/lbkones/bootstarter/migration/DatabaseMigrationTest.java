package io.github.lbkones.bootstarter.migration;

import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.context.Easy4jContextFactory;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.flyway.Easy4jFlywayMigrationStrategy;
import io.github.lbkones.log.DbLog;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过单体 Starter 验证框架表初始化与 Flyway 版本迁移的先后顺序。
 * 每个用例只保活自己的 H2 内存库，容器重启后仍能读取前一次迁移记录。
 */
class DatabaseMigrationTest {

    /**
     * 从只有 V1 历史的库升级到 V2，检查框架表先于迁移脚本创建，
     * 已有数据和历史记录保留，再次启动不会重放任一脚本。
     *
     * @param directory 当前用例独享的迁移目录
     * @throws Exception 写入脚本、启动应用或读取数据库失败
     */
    @Test
    void upgradesExistingHistoryOnceAndInitializesFrameworkTablesFirst(@TempDir Path directory) throws Exception {
        String url = "jdbc:h2:mem:migration_" + UUID.randomUUID();
        var source = new TempDataSource("org.h2.Driver", url, "sa", "");
        try (var keeper = source.getConnection()) {
            Files.writeString(directory.resolve("V1__init.sql"), """
                    CREATE TABLE sample_note (id BIGINT PRIMARY KEY, content VARCHAR(255) NOT NULL);
                    INSERT INTO sample_note VALUES (1, 'before upgrade');
                    """);
            /*
             * 使用升级前的 Flyway 实际导出的历史表和业务数据，不让新版重新生成 V1 记录。
             */
            new ResourceDatabasePopulator(new ClassPathResource("fixtures/flyway-11-history.sql")).execute(source);
            var original = Flyway.configure().dataSource(source).table("sys_flyway_schema_history")
                    .locations("filesystem:" + directory).load().info().current();

            /*
             * V2 直接访问操作日志表。若迁移先于框架的动态建表运行，第一轮启动就会失败。
             * 两个版本均不使用 IF NOT EXISTS，避免重复执行被脚本自身掩盖。
             */
            Files.writeString(directory.resolve("V2__audit.sql"), """
                    ALTER TABLE sample_note ADD COLUMN audit_count BIGINT;
                    UPDATE sample_note SET audit_count = (SELECT COUNT(*) FROM sys_operation_logs);
                    """);
            for (int boot = 1; boot <= 2; boot++) {
                try (var context = start(url, directory)) {
                    assertInstanceOf(Easy4jFlywayMigrationStrategy.class,
                            context.getBean(FlywayMigrationStrategy.class));
                    var jdbc = new JdbcTemplate(context.getBean(DataSource.class));
                    assertEquals(List.of("before upgrade"), jdbc.queryForList(
                            "SELECT content FROM sample_note WHERE audit_count = 0", String.class));
                    var info = context.getBean(Flyway.class).info();
                    var applied = info.applied();
                    assertEquals(2, applied.length);
                    assertEquals(original.getVersion(), applied[0].getVersion());
                    assertEquals(original.getChecksum(), applied[0].getChecksum());
                    assertEquals(original.getInstalledOn(), applied[0].getInstalledOn());
                    assertEquals("2", applied[1].getVersion().getVersion());
                    assertEquals(0, info.pending().length);
                    verifyFrameworkWrites(jdbc, boot);
                }
            }
        }
    }

    /**
     * 从锁和请求日志的正常入口读写框架表，复现容器重启后沿用已关闭连接池的故障。
     *
     * @param jdbc 用于核对本次启动实际主库的查询模板
     * @param boot 从一开始的启动次数，也是同一主库应保留的测试日志条数
     */
    private void verifyFrameworkWrites(JdbcTemplate jdbc, int boot) {
        String key = "migration-test";
        var lock = Easy4jContextFactory.sysLock();
        lock.lock(key, 1, "verify migration");
        try {
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM sys_lock WHERE id = ?", Integer.class, key));
        } finally {
            lock.unLock(key);
        }

        var request = DbLog.beginRequest(key, "migration", true);
        assertNotNull(request);
        try {
            assertEquals(boot, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_log_record WHERE tag = ?", Integer.class, key));
        } finally {
            DbLog.detachRequest(request);
        }
    }

    /**
     * 错误的迁移脚本必须阻止应用启动。修正脚本后，同一主库应能清理失败记录并重新迁移。
     *
     * @param directory 当前用例独享的迁移目录
     * @throws Exception 写入脚本、重启应用或读取数据库失败
     */
    @Test
    void failsStartupAndRetriesTheCorrectedMigration(@TempDir Path directory) throws Exception {
        String url = "jdbc:h2:mem:retry_" + UUID.randomUUID();
        var source = new TempDataSource("org.h2.Driver", url, "sa", "");
        try (var keeper = source.getConnection()) {
            Path script = directory.resolve("V1__retry.sql");
            Files.writeString(script, "INSERT INTO missing_table VALUES (1);");
            var failure = assertThrows(BeanCreationException.class, () -> {
                try (var ignored = start(url, directory)) {
                    fail("脚本失败后应用不应完成启动");
                }
            });
            assertTrue(failure.contains(FlywayException.class));
            assertTrue(failure.getMessage().contains("V1__retry.sql"), failure::getMessage);
            assertTrue(failure.getMostSpecificCause().getMessage().contains("MISSING_TABLE"));

            Files.writeString(script, "CREATE TABLE retry_result (id BIGINT PRIMARY KEY);");
            try (var context = start(url, directory)) {
                var flyway = context.getBean(Flyway.class);
                assertEquals("1", flyway.info().current().getVersion().getVersion());
                assertEquals(0, flyway.info().pending().length);
                assertDoesNotThrow(flyway::validate);
            }
        }
    }

    /**
     * 以标准数据源和 Flyway 开关启动实际应用，外部脚本只在本次测试中可见。
     *
     * @param url H2 内存数据库地址，不含凭据
     * @param directory 临时迁移脚本目录
     * @return 已启动的应用上下文，调用方负责关闭
     */
    private ConfigurableApplicationContext start(String url, Path directory) {
        return SpringApplication.run(Application.class,
                "--server.port=0", "--easy4j.server-name=migration-test",
                "--easy4j.data-source-url=" + url + "@sa:",
                "--easy4j.operate-log-enable=true", "--easy4j.flyway-enable=true",
                "--spring.flyway.locations=filesystem:" + directory,
                "--logging.level.root=WARN");
    }

    /**
     * 将扫描范围限定在当前测试包，使用完整单体服务的自动装配。
     */
    @Easy4JStarter
    static class Application {
    }
}
