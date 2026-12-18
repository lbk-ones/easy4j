package io.github.lbkones.schedule;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.quartz.Job;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.PersistJobDataAfterExecution;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;
import org.springframework.scheduling.quartz.SpringBeanJobFactory;

import java.lang.reflect.Method;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用真实的 Quartz JDBC 存储验证并发标记可持久化，同一任务后续触发会等待之前的执行完成。
 */
class ScheduleJobConcurrencyTest {
    /**
     * 写入旧任务后刷新并发规则，用闩锁延长第一次执行，再提交第二次触发。
     * 集群场景将第一个调度器置于待机，让第二个调度器接手待执行的触发。
     *
     * @param clustered 是否使用两个共享 JDBC 存储且实例 ID 不同的调度器
     * @param methodJob 是否通过方法注解注册任务，false 时使用带状态保存能力的类任务
     * @throws Exception 调度器、数据库或反射准备失败，或等待执行意外中断
     */
    @ParameterizedTest
    @CsvSource({"false, true", "true, true", "true, false"})
    void serializesExistingJobsAfterRefreshingTheirConcurrency(boolean clustered, boolean methodJob) throws Exception {
        String name = "schedule-" + UUID.randomUUID();
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1");
        source.setUser("sa");
        new ResourceDatabasePopulator(new ClassPathResource("org/quartz/impl/jdbcjobstore/tables_h2.sql")).execute(source);

        Execution execution = new Execution();
        try (GenericApplicationContext application = new GenericApplicationContext()) {
            application.registerBean(Execution.class, () -> execution);
            application.refresh();
            SchedulerFactoryBean firstFactory = newScheduler(source, application, name, "first", clustered);
            SchedulerFactoryBean secondFactory = null;
            try {
                if (clustered) {
                    secondFactory = newScheduler(source, application, name, "second", true);
                }
                Scheduler first = firstFactory.getScheduler();
                Scheduler second = clustered ? secondFactory.getScheduler() : first;
                first.getContext().put("execution", execution);
                second.getContext().put("execution", execution);

                Method method = methodJob ? MethodTask.class.getMethod("run", JobExecutionContext.class) : null;
                Class<? extends Job> jobClass = methodJob ? DelegatingJob.class : ClassTask.class;
                Easy4jSchedule policy = methodJob ? method.getAnnotation(Easy4jSchedule.class)
                        : ClassTask.class.getAnnotation(Easy4jSchedule.class);
                String jobName = methodJob ? ScheduleJobProcessor.getMethodJobName(method, MethodTask.class, policy)
                        : policy.name();
                JobDetail oldJob = ScheduleJobProcessor.getJobDetail(jobClass,
                        DefaultPolicy.class.getAnnotation(Easy4jSchedule.class), jobName);
                oldJob.getJobDataMap().put("saved", "keep");
                first.addJob(oldJob, false);
                assertFalse(first.getJobDetail(oldJob.getKey()).isConcurrentExecutionDisallowed());

                JobDetail desired = ScheduleJobProcessor.getJobDetail(jobClass, policy, jobName);
                ScheduleJobStart.refreshJobConcurrency(first, desired);
                JobDetail persisted = second.getJobDetail(desired.getKey());
                assertTrue(persisted.isConcurrentExecutionDisallowed());
                assertEquals(!methodJob, persisted.isPersistJobDataAfterExecution());
                assertEquals("keep", persisted.getJobDataMap().getString("saved"));
                /*
                 * 从另一节点读取分片数，确认控制台编辑保留 JDBC 中的串行包装和业务参数。
                 * 带有执行后状态回写的任务不能编辑，避免随后被运行中的快照覆盖。
                 */
                var api = new Easy4jScheduler(first);
                assertEquals(methodJob, api.updateShardCount(desired.getKey(), 3, 1));
                JobDetail edited = second.getJobDetail(desired.getKey());
                assertEquals(methodJob ? 3 : 1, ShardInfo.count(edited));
                assertTrue(edited.isConcurrentExecutionDisallowed());
                assertEquals("keep", edited.getJobDataMap().getString("saved"));
                ScheduleJobStart.refreshJobConcurrency(first, oldJob);
                assertFalse(second.getJobDetail(desired.getKey()).isConcurrentExecutionDisallowed());
                ScheduleJobStart.refreshJobConcurrency(first, desired);

                Trigger registered = ScheduleJobProcessor.getTrigger(jobClass, jobName, policy, "", Function.identity(),
                        method, methodJob ? MethodTask.class : null);
                Trigger firstTrigger = TriggerBuilder.newTrigger()
                        .withIdentity(registered.getKey())
                        .forJob(registered.getJobKey())
                        .usingJobData(registered.getJobDataMap())
                        .withSchedule(SimpleScheduleBuilder.simpleSchedule())
                        .build();
                first.scheduleJob(firstTrigger);
                first.start();
                assertEquals("first", execution.nodes.poll(10, TimeUnit.SECONDS));

                Trigger secondTrigger = firstTrigger.getTriggerBuilder()
                        .withIdentity("second", policy.group())
                        .startNow()
                        .build();
                second.scheduleJob(secondTrigger);
                if (clustered) {
                    first.standby();
                    second.start();
                }
                assertEquals(Trigger.TriggerState.BLOCKED, second.getTriggerState(secondTrigger.getKey()));
                execution.release.countDown();
                assertEquals(clustered ? "second" : "first", execution.nodes.poll(10, TimeUnit.SECONDS));
            } finally {
                execution.release.countDown();
                try {
                    firstFactory.destroy();
                } finally {
                    if (secondFactory != null) {
                        secondFactory.destroy();
                    }
                }
            }
        }
    }

    /**
     * 创建一个尚未启动的调度器，每个节点通过自身的任务工厂访问同一个测试容器。
     *
     * @param source 已初始化 Quartz 表的 JDBC 数据源
     * @param application 用于注入任务依赖的测试容器
     * @param name 逻辑调度器名，集群各节点相同
     * @param instanceId 当前调度器实例的唯一标识
     * @param clustered 是否开启 JDBC 集群
     * @return 已初始化的工厂，由测试在结束时销毁
     * @throws Exception Spring 或 Quartz 初始化失败
     */
    private static SchedulerFactoryBean newScheduler(JdbcDataSource source, GenericApplicationContext application,
                                                      String name, String instanceId, boolean clustered) throws Exception {
        Properties properties = new Properties();
        properties.setProperty("org.quartz.scheduler.instanceId", instanceId);
        properties.setProperty("org.quartz.scheduler.idleWaitTime", "1000");
        properties.setProperty("org.quartz.threadPool.class", Easy4jScheduleThreadPool.class.getName());
        properties.setProperty("org.quartz.threadPool.threadCount", "2");
        properties.setProperty("org.quartz.jobStore.isClustered", Boolean.toString(clustered));
        properties.setProperty("org.quartz.jobStore.acquireTriggersWithinLock", "true");

        SpringBeanJobFactory jobFactory = new SpringBeanJobFactory();
        jobFactory.setApplicationContext(application);
        SchedulerFactoryBean factory = new SchedulerFactoryBean();
        factory.setDataSource(source);
        factory.setSchedulerName(name);
        factory.setQuartzProperties(properties);
        factory.setJobFactory(jobFactory);
        factory.setWaitForJobsToCompleteOnShutdown(true);
        factory.afterPropertiesSet();
        return factory;
    }

    /**
     * 两个任务入口共用的控制对象，记录执行节点，并让第一次任务保持运行直到测试释放它。
     */
    static final class Execution {
        private final CountDownLatch release = new CountDownLatch(1);
        private final LinkedBlockingQueue<String> nodes = new LinkedBlockingQueue<>();

        /**
         * 记录当前节点并等待测试完成阻塞状态断言。
         *
         * @param context 当前触发的任务上下文
         * @throws JobExecutionException 读取节点标识失败或等待异常
         */
        void run(JobExecutionContext context) throws JobExecutionException {
            try {
                nodes.add(context.getScheduler().getSchedulerInstanceId());
                if (!release.await(15, TimeUnit.SECONDS)) {
                    throw new JobExecutionException("等待释放测试任务超时");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new JobExecutionException(e);
            } catch (SchedulerException e) {
                throw new JobExecutionException(e);
            }
        }
    }

    /**
     * 提供默认并发配置，模拟任务在增加串行设置前使用的注解值。
     */
    @Easy4jSchedule(group = "test-group")
    private static class DefaultPolicy {
    }

    /**
     * 模拟方法注解任务，由现有代理调用其业务方法。
     */
    public static class MethodTask {
        /**
         * 让所在调度器的测试控制对象记录实际方法调用。
         *
         * @param context 当前 Quartz 触发的任务上下文
         * @throws Exception 读取节点上下文或执行测试任务失败
         */
        @Easy4jSchedule(name = "method-task", group = "test-group", fixedRate = 650, allowConcurrent = false)
        public void run(JobExecutionContext context) throws Exception {
            Execution execution = (Execution) context.getScheduler().getContext().get("execution");
            assertNotNull(execution);
            execution.run(context);
        }
    }

    /**
     * 带 Spring 构造器注入和 Quartz 状态保存声明的任务，验证串行包装后仍使用这些能力。
     */
    @PersistJobDataAfterExecution
    @Easy4jSchedule(name = "class-task", group = "test-group", fixedRate = 650, allowConcurrent = false)
    public static class ClassTask implements Job {
        private final Execution execution;

        /**
         * 注入当前测试的执行控制对象。
         *
         * @param execution 同一测试各个节点共用的执行控制对象
         */
        public ClassTask(Execution execution) {
            this.execution = execution;
        }

        /**
         * 记录任务执行所属节点，并保留 Quartz 传入的上下文。
         *
         * @param context 当前 Quartz 触发的任务上下文
         * @throws JobExecutionException 测试任务执行失败
         */
        @Override
        public void execute(JobExecutionContext context) throws JobExecutionException {
            execution.run(context);
        }
    }
}
