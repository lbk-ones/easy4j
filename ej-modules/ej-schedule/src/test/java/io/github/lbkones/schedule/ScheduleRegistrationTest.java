package io.github.lbkones.schedule;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.lock.DbLock;
import io.github.lbkones.schedule.fixture.ScheduleFixtures;
import org.junit.jupiter.api.Test;
import org.quartz.CronTrigger;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerMetaData;
import org.quartz.Trigger;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;

import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * 通过 Spring 注册入口和内存调度器验证扫描隔离、手动触发及重启刷新。
 */
class ScheduleRegistrationTest {
    /**
     * 禁用时无需实际的 JDBC 数据源即可计算初始化策略，扫描和启动阶段都不应访问任务表。
     * 切换为内存模式时继续允许调度。
     */
    @Test
    void skipsOnlyJdbcSchedulingWhenDisabled() {
        var env = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true")
                .withProperty("spring.datasource.url", "jdbc:h2:mem:schedule");
        try (var ignored = Easy4j.useEnvironment(env); var application = new AnnotationConfigApplicationContext()) {
            var processor = new Environment();
            processor.configEnvironment = env;
            assertThat(processor.getProperties().getProperty("spring.quartz.jdbc.initialize-schema")).isEqualTo("never");
            application.setEnvironment(env);
            application.register(ScheduleFixtures.class);
            application.refresh();
            assertThat(application.getBeansOfType(JobDetail.class)).isEmpty();
            Scheduler scheduler = mock(Scheduler.class);
            var listener = new ScheduleJobStart(scheduler, new Easy4jScheduler(scheduler));
            listener.setApplicationContext(application);
            listener.onApplicationEvent(new ContextRefreshedEvent(application));
            verifyNoInteractions(scheduler);
            env.setProperty("spring.quartz.job-store-type", "memory");
            assertThat(Config.isJdbcSchedulingDisabled(env)).isFalse();
        }
    }

    /**
     * 在两个容器中独立扫描同一组任务。签名错误和重叠扫描不影响其他任务，同名不同组各自注册。
     * 手动触发只携带任务明细时，代理仍能调用所属容器的 Bean 并传递重试指令。
     */
    @Test
    void keepsRegistrationsLocalAndRoutesManualMethodTriggers() {
        try (var first = context("0 0 8 * * ?"); var second = context("0 0 9 * * ?")) {
            var keys = first.getBeansOfType(JobDetail.class).values().stream().map(JobDetail::getKey);
            assertThat(keys).containsExactlyInAnyOrder(
                    JobKey.jobKey("shared", "first"), JobKey.jobKey("shared", "second"),
                    JobKey.jobKey("Methods_tickmethod", "report.north"));
            assertThat(second.getBeansOfType(JobDetail.class)).hasSize(3);
            assertThat(first.getBean("Methods_tickmethodATiger", CronTrigger.class).getCronExpression())
                    .isEqualTo("0 0 8 * * ?");
            assertThat(second.getBean("Methods_tickmethodATiger", CronTrigger.class).getCronExpression())
                    .isEqualTo("0 0 9 * * ?");

            DelegatingJob delegate = new DelegatingJob();
            delegate.setApplicationContext(first);
            JobExecutionContext triggerContext = mock(JobExecutionContext.class);
            when(triggerContext.getJobDetail()).thenReturn(first.getBean("Methods_tickmethodJobDetail", JobDetail.class));
            JobExecutionException failure = assertThrows(JobExecutionException.class, () -> delegate.executeJob(triggerContext));
            assertThat(failure.refireImmediately()).isTrue();
            assertThat(first.getBean(ScheduleFixtures.Methods.class).calls()).isEqualTo(1);
            assertThat(second.getBean(ScheduleFixtures.Methods.class).calls()).isZero();
        }
    }

    /**
     * 在内存调度器中注册本机处理器和仅限远端的一次性任务。
     * 业务参数不能伪造单片补跑或覆盖分片总数，编辑持久任务也不能改写旧快照和业务参数。
     *
     * @throws Exception 注册、读取或关闭调度器失败
     */
    @Test
    void managesOnlyDurableRoutedDefinitionsAndKeepsBusinessData() throws Exception {
        var factory = newScheduler();
        try {
            Scheduler scheduler = factory.getScheduler();
            var api = new Easy4jScheduler(scheduler);
            JobKey key = JobKey.jobKey("daily", "report");
            var data = new JobDataMap();
            data.put("tenant", "north");
            data.put(ScheduleConstants.SHARD_COUNT, 7);
            data.put(ScheduleConstants.SHARD_INDEX, 2);
            data.put(ScheduleConstants.EXPECTED_SHARD_COUNT, 7);
            var job = new JobInfo()
                    .setJobGroup(key.getGroup())
                    .setJobName(key.getName())
                    .setCronTab("0 0 8 * * ?")
                    .setHandler("report.daily")
                    .setJobDataMap(data)
                    .setShardCount(4);
            api.scheduleJob(job);
            JobDetail snapshot = scheduler.getJobDetail(key);
            assertThat(data.getInt(ScheduleConstants.SHARD_COUNT)).isEqualTo(7);
            assertThat(snapshot.getJobDataMap())
                    .doesNotContainKeys(ScheduleConstants.SHARD_INDEX, ScheduleConstants.EXPECTED_SHARD_COUNT);
            assertThat(api.updateShardCount(key, 256, 4)).isTrue();
            assertThat(api.updateShardCount(key, 1, 4)).isFalse();
            assertThat(ShardInfo.count(snapshot)).isEqualTo(4);
            assertThat(api.getAllJobs()).extracting(JobInfo::getShardCount).containsExactly(256);
            assertThat(scheduler.getJobDetail(key).getJobDataMap())
                    .containsEntry("tenant", "north")
                    .containsEntry(ScheduleConstants.HANDLER, "report.daily");

            /*
             * 一次性任务的执行范围在提交时确定，拒绝修改以免误将临时定义改成永久任务。
             */
            JobKey once = JobKey.jobKey("once", key.getGroup());
            api.scheduleTempJob(job.setJobName(once.getName()).setWorkerOnly(true).setDispatch(true));
            assertThat(ShardInfo.count(scheduler.getJobDetail(once))).isEqualTo(4);
            assertThat(api.updateShardCount(once, 2, 4)).isFalse();

            /*
             * 模拟升级前没有分片字段的持久任务，以及绕过路由代理的原生 Quartz 任务。
             */
            var legacy = JobBuilder.newJob(RoutingJob.class)
                    .withIdentity("legacy")
                    .usingJobData(ScheduleConstants.HANDLER, "report.daily")
                    .storeDurably()
                    .build();
            scheduler.addJob(legacy, false);
            assertThat(api.updateShardCount(legacy.getKey(), 3, 1)).isTrue();
            var plain = JobBuilder.newJob(ScheduleFixtures.First.class).withIdentity("plain").storeDurably().build();
            scheduler.addJob(plain, false);
            assertThat(api.updateShardCount(plain.getKey(), 3, 1)).isFalse();
            api.deleteJob(key);
            assertThat(api.updateShardCount(key, 3, 256)).isFalse();
        } finally {
            factory.destroy();
        }
    }

    /**
     * 非法注解和动态定义在 Quartz 写入前失败，直接注册原生执行类也不能要求分片。
     */
    @Test
    void rejectsInvalidCountsBeforeWritingToQuartz() {
        Scheduler scheduler = mock(Scheduler.class);
        var api = new Easy4jScheduler(scheduler);
        var job = new JobInfo().setJobGroup("report").setJobName("daily").setHandler("report.daily");
        assertThat(job.getShardCount()).isEqualTo(1);
        assertThrows(IllegalArgumentException.class, () -> api.scheduleJob(job.setShardCount(0)));
        assertThrows(IllegalArgumentException.class, () ->
                api.scheduleTempJob(job.setShardCount(ScheduleConstants.MAX_SHARD_COUNT + 1)));
        job.setJobClass(ScheduleFixtures.First.class).setHandler(null).setShardCount(2);
        assertThrows(IllegalArgumentException.class, () -> api.scheduleTempJob(job));
        assertThrows(IllegalArgumentException.class, () -> api.updateShardCount(JobKey.jobKey("daily"), -1, 1));
        assertThrows(IllegalArgumentException.class, () -> api.updateShardCount(JobKey.jobKey("daily"), 2, 0));
        verifyNoInteractions(scheduler);
        var policy = InvalidShards.class.getAnnotation(Easy4jSchedule.class);
        assertThrows(IllegalArgumentException.class, () ->
                ScheduleJobProcessor.getJobDetail(ScheduleFixtures.First.class, policy, "bad-shards"));
    }

    /**
     * 只提供非法注解值，避免在其他扫描测试中注册此类型。
     */
    @Easy4jSchedule(shardCount = 0)
    private static class InvalidShards {
    }

    /**
     * 验证启动刷新采用已解析的 Cron 配置和注解分片数，恢复待机的调度器，并保留暂停的触发器。
     *
     * @throws Exception 内存调度器初始化、更新或关闭失败
     */
    @Test
    void resumesStandbySchedulerAndKeepsPausedTriggerDuringRefresh() throws Exception {
        try (var application = context("0 0 8 * * ?")) {
            var factory = newScheduler();
            try {
                Scheduler scheduler = factory.getScheduler();
                var api = new Easy4jScheduler(scheduler);
                JobDetail job = application.getBean("Methods_tickmethodJobDetail", JobDetail.class);
                Trigger desired = application.getBean("Methods_tickmethodATiger", Trigger.class);
                scheduler.scheduleJob(job, desired);
                api.updateCronTrigger(desired.getKey().getName(), desired.getKey().getGroup(), "0 0 7 * * ?");
                scheduler.pauseTrigger(desired.getKey());
                assertThat(api.updateShardCount(job.getKey(), 5, 3)).isTrue();
                assertThat(scheduler.getTriggerState(desired.getKey())).isEqualTo(Trigger.TriggerState.PAUSED);
                assertThat(ShardInfo.count(scheduler.getJobDetail(job.getKey()))).isEqualTo(5);
                scheduler.start();
                scheduler.standby();

                var listener = new ScheduleJobStart(scheduler, api);
                listener.setApplicationContext(application);
                listener.onApplicationEvent(new ContextRefreshedEvent(application));

                assertThat(scheduler.isInStandbyMode()).isFalse();
                assertThat(ShardInfo.count(scheduler.getJobDetail(job.getKey()))).isEqualTo(3);
                assertThat(scheduler.getTriggerState(desired.getKey())).isEqualTo(Trigger.TriggerState.PAUSED);
                assertThat(((CronTrigger) scheduler.getTrigger(desired.getKey())).getCronExpression())
                        .isEqualTo("0 0 8 * * ?");
                api.updateCronTrigger(desired.getKey().getName(), desired.getKey().getGroup(), "0 0 9 * * ?");
                assertThat(scheduler.getTriggerState(desired.getKey())).isEqualTo(Trigger.TriggerState.PAUSED);
            } finally {
                factory.destroy();
            }
        }
    }

    /**
     * 模拟另一台 JDBC 集群节点持有刷新锁，验证当前节点仍能启动调度器。
     *
     * @throws Exception 模拟的 Quartz 启动调用失败
     */
    @Test
    void startsClusterNodeWhenRefreshLockIsAlreadyHeld() throws Exception {
        try (var application = new AnnotationConfigApplicationContext(); var easy4j = mockStatic(Easy4j.class)) {
            application.refresh();
            Scheduler scheduler = mock(Scheduler.class);
            SchedulerMetaData metadata = mock(SchedulerMetaData.class);
            when(scheduler.getMetaData()).thenReturn(metadata);
            when(metadata.isJobStoreClustered()).thenReturn(true);
            DbLock lock = mock(DbLock.class);
            Easy4jContext easy4jContext = mock(Easy4jContext.class);
            easy4j.when(Easy4j::getContext).thenReturn(easy4jContext);
            when(easy4jContext.get(DbLock.class)).thenReturn(lock);
            doThrow(new IllegalStateException("锁已被其他节点持有")).when(lock).lock(anyString(), anyInt(), anyString());

            var listener = new ScheduleJobStart(scheduler, new Easy4jScheduler(scheduler));
            listener.setApplicationContext(application);
            listener.onApplicationEvent(new ContextRefreshedEvent(application));

            verify(scheduler).start();
        }
    }

    /**
     * 创建独立的内存调度器，先在待机状态检查任务定义，按需启动。
     *
     * @return 已初始化的调度器工厂，调用方在测试结束时销毁
     * @throws Exception Quartz 工厂初始化失败
     */
    private static SchedulerFactoryBean newScheduler() throws Exception {
        var factory = new SchedulerFactoryBean();
        factory.setSchedulerName("schedule-registration-" + UUID.randomUUID());
        var settings = new Properties();
        settings.setProperty("org.quartz.threadPool.threadCount", "1");
        factory.setQuartzProperties(settings);
        factory.setWaitForJobsToCompleteOnShutdown(true);
        factory.afterPropertiesSet();
        return factory;
    }

    /**
     * 启动扫描测试容器，使用容器自己的属性解析 Cron 并注册方法任务的业务 Bean。
     *
     * @param expression 当前容器的任务 Cron 配置
     * @return 已刷新的容器，由调用方关闭
     */
    private static AnnotationConfigApplicationContext context(String expression) {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("schedule-test",
                Map.of("report.cron", expression)));
        context.register(ScheduleFixtures.class);
        context.registerBean(ScheduleFixtures.Methods.class);
        context.refresh();
        return context;
    }
}
