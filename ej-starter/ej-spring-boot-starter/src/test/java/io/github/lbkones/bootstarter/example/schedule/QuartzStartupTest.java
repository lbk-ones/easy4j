package io.github.lbkones.bootstarter.example.schedule;

import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.Easy4jScheduler;
import io.github.lbkones.schedule.EnableEasy4jSchedule;
import org.junit.jupiter.api.Test;
import org.quartz.CronTrigger;
import org.quartz.Job;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过完整单体 Starter 验证 Quartz 的自动装配、任务扫描和实际执行。
 * 每次关闭容器都由 Spring 停止调度器。重启用例额外持有一条连接保活独立 H2 库。
 */
class QuartzStartupTest {
    static final String GROUP = "report";
    private static final JobKey CLASS_JOB = JobKey.jobKey("DailyReport", GROUP);
    private static final JobKey METHOD_JOB = JobKey.jobKey("Reports_refreshCache", GROUP);
    private static final String FIRST_CRON = "0 0 8 1 1 ? 2090";
    private static final String SECOND_CRON = "0 0 9 1 1 ? 2090";

    /**
     * 同一个禁用开关应阻止 JDBC 任务扫描和启动，但保留不需要表的内存任务。
     *
     * @throws Exception 启动失败、调度器状态不可读或等待任务执行被中断
     */
    @Test
    void disablesOnlyJdbcJobsWhenSchemaCreationIsForbidden() throws Exception {
        String url = "jdbc:h2:mem:disabled_" + UUID.randomUUID();
        try (var context = start(url, "jdbc", true, FIRST_CRON)) {
            assertTrue(context.getBeansOfType(JobDetail.class).isEmpty());
            assertTrue(context.getBeansOfType(Trigger.class).isEmpty());
            assertFalse(context.getBean(Scheduler.class).isStarted());
        }
        try (var context = start(url, "memory", true, FIRST_CRON)) {
            assertFalse(context.getBean(Scheduler.class).getMetaData().isJobStoreSupportsPersistence());
            verifyExecution(context, FIRST_CRON);
        }
    }

    /**
     * 修改 Cron 后在同一数据库上重启，持久任务应保留暂停状态和业务参数，恢复后可再次运行。
     *
     * @throws Exception 启动、读写调度存储或等待任务执行失败
     */
    @Test
    void refreshesJdbcJobsWithoutLosingBusinessDataOrPauseState() throws Exception {
        String url = "jdbc:h2:mem:quartz_" + UUID.randomUUID();
        var source = new TempDataSource("org.h2.Driver", url, "sa", "");
        try (var keeper = source.getConnection()) {
            try (var context = start(url, "jdbc", false, FIRST_CRON)) {
                Scheduler scheduler = context.getBean(Scheduler.class);
                assertTrue(scheduler.getMetaData().isJobStoreClustered());
                verifyExecution(context, FIRST_CRON);
                /*
                 * 模拟控制台暂停和业务侧保存的进度，只有实际复用数据库才能在下次启动时读到。
                 */
                JobDetail report = scheduler.getJobDetail(CLASS_JOB);
                report.getJobDataMap().put("progress", 17);
                scheduler.addJob(report, true);
                scheduler.pauseJob(CLASS_JOB);
            }
            try (var context = start(url, "jdbc", false, SECOND_CRON)) {
                Scheduler scheduler = context.getBean(Scheduler.class);
                assertEquals(17, scheduler.getJobDetail(CLASS_JOB).getJobDataMap().getInt("progress"));
                var key = scheduler.getTriggersOfJob(CLASS_JOB).get(0).getKey();
                assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(key));
                scheduler.resumeJob(CLASS_JOB);
                verifyExecution(context, SECOND_CRON);
            }
        }
    }

    /**
     * 检查调度器实际保存的定义及两个任务在所属应用中的执行结果。
     *
     * @param context 已启动的应用，由调用方关闭
     * @param cron 类任务解析占位符后应使用的计划
     * @throws Exception 读取或触发任务失败、等待工作线程时被中断
     */
    private void verifyExecution(ConfigurableApplicationContext context, String cron) throws Exception {
        Scheduler scheduler = context.getBean(Scheduler.class);
        assertTrue(scheduler.isStarted());
        assertEquals(Set.of(CLASS_JOB, METHOD_JOB), scheduler.getJobKeys(GroupMatcher.jobGroupEquals(GROUP)));
        assertEquals(2, scheduler.getTriggerKeys(GroupMatcher.triggerGroupEquals(GROUP)).size());
        assertTrue(scheduler.getJobDetail(CLASS_JOB).isConcurrentExecutionDisallowed());
        var daily = assertInstanceOf(CronTrigger.class, scheduler.getTriggersOfJob(CLASS_JOB).get(0));
        assertEquals(cron, daily.getCronExpression());
        assertEquals("Asia/Shanghai", daily.getTimeZone().getID());
        var refresh = assertInstanceOf(SimpleTrigger.class, scheduler.getTriggersOfJob(METHOD_JOB).get(0));
        assertEquals(3_600_000, refresh.getRepeatInterval());

        /*
         * 先等待方法任务按初始化延时自动运行，再从业务 API 手动触发远期类任务。
         * 通过本容器的 Bean 接收回执，避免静态计数器掩盖重复注册或注入旧实例。
         */
        var completed = context.getBean(Reports.class).completed;
        assertEquals(METHOD_JOB, completed.poll(10, TimeUnit.SECONDS));
        context.getBean(Easy4jScheduler.class).startJob(CLASS_JOB.getName(), CLASS_JOB.getGroup());
        assertEquals(CLASS_JOB, completed.poll(10, TimeUnit.SECONDS));
    }

    /**
     * 使用应用的正常启动路径，任务、数据库和线程均由 Spring 配置和托管。
     *
     * @param url 测试专用 H2 内存库地址，不含凭据
     * @param store Quartz 存储类型，取 jdbc 或 memory
     * @param disabled 是否禁止自动建表
     * @param cron 类任务的调度表达式
     * @return 应用上下文，由调用方关闭
     */
    private ConfigurableApplicationContext start(String url, String store, boolean disabled, String cron) {
        return SpringApplication.run(Application.class,
                "--server.address=127.0.0.1", "--server.port=0", "--easy4j.server-name=quartz-test",
                "--easy4j.data-source-url=" + url + "@sa:",
                "--easy4j.schedule.host=127.0.0.1", "--easy4j.rpc.server.bind-address=127.0.0.1",
                "--spring.quartz.job-store-type=" + store,
                "--spring.quartz.wait-for-jobs-to-complete-on-shutdown=true",
                "--easy4j.disabled.db.autoddl=" + disabled,
                "--report.cron=" + cron, "--logging.level.root=WARN");
    }

    /**
     * 使用启动类所在包作为调度扫描的默认范围。
     */
    @Easy4JStarter
    @EnableEasy4jSchedule
    static class Application {
    }

    /**
     * 类任务使用默认名称，依赖由 Spring 任务工厂在每次执行前注入。
     */
    @Easy4jSchedule(group = GROUP, cron = "${report.cron}", allowConcurrent = false)
    public static class DailyReport implements Job {
        @Autowired
        private Reports reports;

        /**
         * 把类任务的实际任务键写回所属应用。
         *
         * @param context 调度器分配的本次执行上下文
         */
        @Override
        public void execute(JobExecutionContext context) {
            reports.completed.add(context.getJobDetail().getKey());
        }
    }
}
