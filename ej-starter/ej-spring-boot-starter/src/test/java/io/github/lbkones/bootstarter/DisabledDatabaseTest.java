package io.github.lbkones.bootstarter;

import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.sauth.session.DbSessionStrategy;
import io.github.lbkones.pure.bean.ReflectUtil;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用完整单体 Starter 和独立的内存库检查启动后的表与任务状态。
 * 每个用例关闭容器和连接池，不依赖预建表或外部中间件。
 */
class DisabledDatabaseTest {

    /**
     * 将开关仅放在配置文件中，复现命令行直接传参无法发现的加载顺序问题。
     * 模拟已有的 JDBC 调度配置，确认禁用开关可以阻止 Boot 建表和自动启动轮询。
     *
     * @param name 本轮存放开关的配置文件名
     * @param directory 当前用例的配置目录
     * @throws Exception 本地配置写入或启动验证失败
     */
    @ParameterizedTest
    @ValueSource(strings = {"application.yaml", "bootstrap.properties"})
    void noInternalTables(String name, @TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve(name), name.endsWith(".yaml")
                ? "easy4j:\n  disabled:\n    db:\n      autoddl: true\n"
                : "easy4j.disabled.db.autoddl=true\n");
        String db = name.substring(0, name.indexOf('.'));
        try (var context = SpringApplication.run(Application.class,
                "--spring.config.location=" + directory.toUri(),
                "--easy4j.server-name=disabled-db",
                "--server.port=0",
                "--easy4j.sauth.enabled=true",
                "--easy4j.sauth.server=true",
                "--easy4j.sauth.register-to-nacos=false",
                "--spring.quartz.job-store-type=jdbc",
                "--spring.quartz.jdbc.initialize-schema=always",
                "--spring.quartz.auto-startup=true",
                "--easy4j.data-source-url=jdbc:h2:mem:" + db + ";QUERY_STATISTICS=TRUE@sa:",
                "--logging.level.root=WARN")) {
            var jdbc = new JdbcTemplate(context.getBean(DataSource.class));
            var tables = jdbc.queryForList(
                    "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC'", String.class);
            var sql = jdbc.queryForList("""
                    SELECT SQL_STATEMENT FROM INFORMATION_SCHEMA.QUERY_STATISTICS
                    WHERE UPPER(SQL_STATEMENT) LIKE '%SYS_%' AND SQL_STATEMENT NOT LIKE '%INFORMATION_SCHEMA%'
                    """, String.class);
            assertTrue(tables.isEmpty(), tables::toString);
            assertTrue(sql.isEmpty(), sql::toString);
            assertTrue(Easy4j.isDbAutoDdlDisabled(context.getEnvironment()));
            assertFalse(context.containsBean("requestLogCleanupScheduler"));
            assertFalse(context.getBean(org.quartz.Scheduler.class).isStarted());
            var sessions = AopTestUtils.getUltimateTargetObject(context.getBean("sessionStrategy"));
            assertInstanceOf(DbSessionStrategy.class, sessions);
            assertNull(ReflectUtil.getFieldValue(sessions, "cleaner"));
        }
    }

    /**
     * 走应用的标准启动注解，不自行排除数据库或调度自动配置。
     */
    @Easy4JStarter
    static class Application {
    }
}
