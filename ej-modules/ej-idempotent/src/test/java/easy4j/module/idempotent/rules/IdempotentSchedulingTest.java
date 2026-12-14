package easy4j.module.idempotent.rules;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.dbaccess.OrmInternal;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mockStatic;

/**
 * 检查幂等表清理的任务登记，避免关闭建表后仍去请求数据库锁。
 */
class IdempotentSchedulingTest {
    /**
     * 用独立登记器验证禁用和默认场景，测试期间不启动真正的调度线程。
     *
     * @throws Exception 存储初始化失败
     */
    @Test
    void registersCleanupOnlyWhenEnabled() throws Exception {
        var environment = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
        try (var ignored = Easy4j.useEnvironment(environment); var orm = mockStatic(OrmInternal.class)) {
            var registrar = new ScheduledTaskRegistrar();
            var storage = new DbEasy4jIdempotentStorage();
            storage.afterPropertiesSet();
            storage.configureTasks(registrar);
            storage.scheduleIdempotentDb();
            orm.verifyNoInteractions();
            assertEquals(0, registrar.getFixedRateTaskList().size());
            environment.setProperty("easy4j.disabled.db.autoddl", "false");
            var enabled = new DbEasy4jIdempotentStorage();
            enabled.afterPropertiesSet();
            enabled.configureTasks(registrar);
            assertEquals(1, registrar.getFixedRateTaskList().size());
        }
    }
}
