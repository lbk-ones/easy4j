package easy4j.infra.quartz;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.json.JacksonUtil;
import org.junit.jupiter.api.Test;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;
import org.springframework.scheduling.quartz.SpringBeanJobFactory;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过真实 Quartz 调度器验证控制台读写接口，覆盖计划计算、参数隔离和指定执行的协作式中断。
 */
class QuartzConsoleControllerTest {
    /**
     * 读取任务与计划，修改已暂停的 Cron，再触发同一任务两次并取消选中的执行。
     *
     * @throws Exception 调度器准备、请求序列化或测试等待失败
     */
    @Test
    void inspectsSchedulesAndOperatesOnTheSelectedExecution() throws Exception {
        var controller = new QuartzConsoleController();
        var task = new MethodTask();
        try (var application = new GenericApplicationContext()) {
            application.registerBean(MethodTask.class, () -> task);
            application.refresh();
            SchedulerFactoryBean factory = schedulerFactory(application);
            try (var scope = Easy4j.useApplicationContext(application)) {
                Scheduler scheduler = factory.getScheduler();
                application.getBeanFactory().registerSingleton("quartzConsoleScheduler", new Easy4jQzScheduler(scheduler));
                Method method = MethodTask.class.getDeclaredMethod("run", JobExecutionContext.class);
                Easy4jQzJob policy = method.getAnnotation(Easy4jQzJob.class);
                var detail = QuartzJobProcessor.getJobDetail(DelegatingJob.class, policy, "console-task");
                detail.getJobDataMap().put(QzConstant.QUARTZ_JOB_CLASS, MethodTask.class.getName());
                detail.getJobDataMap().put(QzConstant.QUARTZ_JOB_CLASS_METHOD, method.getName());
                detail.getJobDataMap().put("saved", "console-test-secret");
                JobKey job = detail.getKey();
                Date future = new Date(System.currentTimeMillis() + 3_600_000);
                Date end = new Date(future.getTime() + 3_600_000);
                Trigger simple = TriggerBuilder.newTrigger().withIdentity("interval", job.getGroup()).forJob(job)
                        .startAt(future).withSchedule(SimpleScheduleBuilder.repeatSecondlyForTotalCount(3, 30)).build();
                CronTrigger cron = TriggerBuilder.newTrigger().withIdentity("cron", job.getGroup()).forJob(job)
                        .withPriority(8).startAt(future).endAt(end).withSchedule(CronScheduleBuilder
                                .cronSchedule("0 0/2 * * * ?").inTimeZone(TimeZone.getTimeZone("UTC"))).build();
                scheduler.scheduleJob(detail, Set.of(cron, simple), false);
                scheduler.pauseTrigger(cron.getKey());
                scheduler.start();

                var dashboard = controller.dashboard();
                assertTrue(dashboard.available());
                assertEquals(1, dashboard.jobCount());
                assertEquals(2, dashboard.triggerCount());
                assertEquals("run", dashboard.jobs().get(0).method());
                assertFalse(JacksonUtil.getMapper().writeValueAsString(dashboard).contains("console-test-secret"));
                var plan = controller.plan(simple.getKey().getName(), simple.getKey().getGroup());
                long start = simple.getStartTime().getTime();
                assertEquals(List.of(start, start + 30_000, start + 60_000), plan.times());

                var jobKey = new QuartzConsoleController.Key(job.getName(), job.getGroup());
                var triggerKey = new QuartzConsoleController.Key(cron.getKey().getName(), cron.getKey().getGroup());
                var response = new MockHttpServletResponse();
                assertTrue(controller.cron(json(new QuartzConsoleController.CronRequest(jobKey, triggerKey,
                        "0 0/5 * * * ?")), response).success());
                var replacement = (CronTrigger) scheduler.getTrigger(cron.getKey());
                assertEquals("0 0/5 * * * ?", replacement.getCronExpression());
                assertEquals("UTC", replacement.getTimeZone().getID());
                assertEquals(8, replacement.getPriority());
                assertEquals(end, replacement.getEndTime());
                assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(cron.getKey()));

                var firstParams = Map.<String, Object>of("number", 7, "options", Map.of("retry", true));
                assertTrue(controller.trigger(json(new QuartzConsoleController.TriggerRequest(jobKey, firstParams)),
                        new MockHttpServletResponse()).success());
                Started first = task.starts.poll(10, TimeUnit.SECONDS);
                assertNotNull(first);
                assertEquals(7, first.number());
                assertEquals(Map.of("retry", true), first.options());
                assertTrue(controller.trigger(json(new QuartzConsoleController.TriggerRequest(jobKey, Map.of("number", 8))),
                        new MockHttpServletResponse()).success());
                Started second = task.starts.poll(10, TimeUnit.SECONDS);
                assertNotNull(second);
                assertEquals(8, second.number());
                assertFalse(scheduler.getJobDetail(job).getJobDataMap().containsKey("number"));
                var running = controller.dashboard();
                assertEquals(2, running.runningCount());
                assertTrue(running.running().stream().allMatch(QuartzConsoleController.Execution::cancellable));

                var otherNode = new MockHttpServletResponse();
                assertFalse(controller.cancel(json(new QuartzConsoleController.CancelRequest(first.id(), "wrong-node")),
                        otherNode).success());
                assertEquals(409, otherNode.getStatus());
                assertTrue(controller.cancel(json(new QuartzConsoleController.CancelRequest(first.id(), running.instanceId())),
                        new MockHttpServletResponse()).success());
                assertEquals(first.id(), task.interruptions.poll(10, TimeUnit.SECONDS));
                assertTrue(controller.cancel(json(new QuartzConsoleController.CancelRequest(second.id(), running.instanceId())),
                        new MockHttpServletResponse()).success());
                assertEquals(second.id(), task.interruptions.poll(10, TimeUnit.SECONDS));
            } finally {
                task.release.countDown();
                factory.destroy();
            }
        }
    }

    /**
     * 检查调度操作对错误归属、保留字段和跨站请求的拒绝路径。
     *
     * @throws Exception 调度器准备或请求序列化失败
     */
    @Test
    void validatesCronTargetsAndManualTriggerParameters() throws Exception {
        var controller = new QuartzConsoleController();
        try (var application = new GenericApplicationContext()) {
            application.refresh();
            SchedulerFactoryBean factory = schedulerFactory(application);
            try (var scope = Easy4j.useApplicationContext(application)) {
                Scheduler scheduler = factory.getScheduler();
                application.getBeanFactory().registerSingleton("quartzConsoleScheduler", new Easy4jQzScheduler(scheduler));
                var job = JobBuilder.newJob(SimpleTask.class).withIdentity("target", "demo").storeDurably().build();
                scheduler.addJob(job, false);
                var key = new QuartzConsoleController.Key("target", "demo");
                var request = new QuartzConsoleController.TriggerRequest(key, Map.of(QzConstant.QUARTZ_JOB_CLASS, "other"));
                var response = new MockHttpServletResponse();
                assertFalse(controller.trigger(json(request), response).success());
                assertEquals(400, response.getStatus());
                assertTrue(scheduler.getTriggersOfJob(job.getKey()).isEmpty());

                var crossSite = json(new QuartzConsoleController.TriggerRequest(key, Map.of()));
                crossSite.addHeader("Sec-Fetch-Site", "cross-site");
                response = new MockHttpServletResponse();
                assertFalse(controller.trigger(crossSite, response).success());
                assertEquals(415, response.getStatus());

                var existing = TriggerKey.triggerKey("exists", "demo");
                scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(existing).forJob(job).build());
                var existingKey = new QuartzConsoleController.Key("exists", "demo");
                response = new MockHttpServletResponse();
                assertFalse(controller.cron(json(new QuartzConsoleController.CronRequest(
                        new QuartzConsoleController.Key("other-job", "demo"), existingKey, "0 0/5 * * * ?")), response).success());
                assertEquals(404, response.getStatus());
                assertNull(controller.plan("missing", "demo").state());
                response = new MockHttpServletResponse();
                assertFalse(controller.cron(json(new QuartzConsoleController.CronRequest(key, existingKey, "invalid")),
                        response).success());
                assertEquals(400, response.getStatus());
                response = new MockHttpServletResponse();
                assertFalse(controller.cron(json(new QuartzConsoleController.CronRequest(key, existingKey, "0 0/5 * * * ?")),
                        response).success());
                assertEquals(409, response.getStatus());
            } finally {
                factory.destroy();
            }
        }
    }

    /**
     * 创建一个独立的内存调度器，使用两个工作线程验证同键执行可以分别取消。
     *
     * @param application 测试中用于业务任务创建的 Spring 容器
     * @return 由调用方销毁的调度器工厂
     * @throws Exception 工厂初始化失败
     */
    private static SchedulerFactoryBean schedulerFactory(GenericApplicationContext application) throws Exception {
        var properties = new Properties();
        properties.setProperty("org.quartz.scheduler.instanceId", "local");
        properties.setProperty("org.quartz.threadPool.class", Easy4jQuartzThreadPool.class.getName());
        properties.setProperty("org.quartz.threadPool.threadCount", "2");
        var jobFactory = new SpringBeanJobFactory();
        jobFactory.setApplicationContext(application);
        var factory = new SchedulerFactoryBean();
        factory.setSchedulerName("console-test-" + UUID.randomUUID());
        factory.setQuartzProperties(properties);
        factory.setJobFactory(jobFactory);
        factory.setWaitForJobsToCompleteOnShutdown(true);
        factory.afterPropertiesSet();
        return factory;
    }

    /**
     * 按真实控制台请求格式构造 JSON。
     *
     * @param body 需要序列化的请求体
     * @return 带内容类型的 POST 请求
     * @throws Exception 请求体无法序列化
     */
    private static MockHttpServletRequest json(Object body) throws Exception {
        var request = new MockHttpServletRequest("POST", "/");
        request.setContentType("application/json; charset=UTF-8");
        request.setCharacterEncoding(StandardCharsets.UTF_8.name());
        request.setContent(JacksonUtil.getMapper().writeValueAsBytes(body));
        return request;
    }

    /**
     * 记录方法任务实际收到的本次参数。
     *
     * @param id 本次触发实例 ID
     * @param number 本次执行收到的示例数字
     * @param options 本次执行收到的嵌套数据，可空
     */
    private record Started(String id, int number, Object options) {}

    /**
     * 用可中断闩锁让多个执行保持运行，分别记录各个触发实例的中断。
     */
    public static class MethodTask {
        private final CountDownLatch release = new CountDownLatch(1);
        private final LinkedBlockingQueue<Started> starts = new LinkedBlockingQueue<>();
        private final LinkedBlockingQueue<String> interruptions = new LinkedBlockingQueue<>();

        /**
         * 记录合并后的手动参数并等待定向取消。
         *
         * @param context 本次执行的 Quartz 上下文
         */
        @Easy4jQzJob(name = "console-task", group = "demo", printLog = false)
        public void run(JobExecutionContext context) {
            var data = context.getMergedJobDataMap();
            String id = context.getFireInstanceId();
            starts.add(new Started(id, data.getInt("number"), data.get("options")));
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                interruptions.add(id);
            }
        }
    }

    /**
     * 提供可注册的类任务供输入校验测试使用。
     */
    public static class SimpleTask implements Job {
        /**
         * 保持任务体为空，测试只读取调度配置。
         *
         * @param context 本次执行的 Quartz 上下文
         */
        @Override
        public void execute(JobExecutionContext context) {
        }
    }
}
