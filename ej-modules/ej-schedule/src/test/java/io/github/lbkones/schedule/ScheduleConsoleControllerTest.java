package io.github.lbkones.schedule;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;
import org.springframework.scheduling.quartz.SpringBeanJobFactory;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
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

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证控制台读写接口，覆盖计划计算、参数隔离、协作中断、历史查询及节点分发控制。
 * 每次测试使用独立的应用上下文，结束时销毁调度器和历史写入线程。
 */
class ScheduleConsoleControllerTest {
    /**
     * 经控制台使用的 Servlet 路由查询 H2 流水。列表不返回日志与参数，详情需要认证，
     * 且服务端只允许清理配置保留期以外的已结束流水。
     *
     * @throws Exception Servlet 调用、数据库或序列化失败
     */
    @Test
    void servesAuthenticatedHistoryAndCleansOnlyExpiredExecutions() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:console-" + UUID.randomUUID());
        source.setUser("sa");
        var servlet = new Easy4jServlet("easy4j-console-ui");
        servlet.setObtainClasses(new Class<?>[]{ScheduleConsoleController.class});
        var config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "console-test");
        String auth = "Basic " + Base64.getEncoder().encodeToString("reader:console-test".getBytes(StandardCharsets.UTF_8));
        servlet.init(config);
        /*
         * 测试保留一个连接，直到后台消费者关闭后再释放 H2 内存库。
         */
        try (var connection = source.getConnection();
             var history = new JobHistory(source, true, 7, 32, 0);
             var application = new GenericApplicationContext()) {
            application.refresh();
            var beans = application.getDefaultListableBeanFactory();
            beans.registerSingleton("history", history);
            var factory = schedulerFactory(application);
            beans.registerDisposableBean("schedulerFactory", factory);
            beans.registerSingleton("schedulerApi", new Easy4jScheduler(factory.getScheduler()));
            try (var scope = Easy4j.useApplicationContext(application)) {
                var running = JobExecutionDetail.builder()
                        .executionId("open")
                        .jobId("demo.job")
                        .handler("sync")
                        .workerId("worker")
                        .dispatched(true)
                        .status(JobExecutionDetail.RUNNING)
                        .startedAt(101)
                        .build();
                history.submit(running);
                history.submit(running.toBuilder()
                        .executionId("old")
                        .status(JobExecutionDetail.SUCCESS)
                        .startedAt(100)
                        .finishedAt(125L)
                        .durationMs(25L)
                        .executionLog("日志内容")
                        .parameters("测试参数")
                        .build());
                await().atMost(10, TimeUnit.SECONDS).until(() -> history.stats(null, null).getTotal() == 2);

                var detail = new MockHttpServletRequest("GET", "/api/schedule/history-detail");
                detail.setParameter("executionId", "old");
                var response = new MockHttpServletResponse();
                servlet.service(detail, response);
                assertEquals(401, response.getStatus());
                detail.addHeader("Authorization", auth);
                response = new MockHttpServletResponse();
                servlet.service(detail, response);
                assertEquals(200, response.getStatus());
                assertEquals("no-store", response.getHeader("Cache-Control"));
                var json = JacksonUtil.getMapper().readTree(response.getContentAsString());
                assertEquals("日志内容", json.get("executionLog").asString());
                assertEquals("测试参数", json.get("parameters").asString());

                var list = new MockHttpServletRequest("GET", "/api/schedule/history");
                list.addHeader("Authorization", auth);
                list.setParameter("from", "100");
                list.setParameter("to", "101");
                list.setParameter("handler", "sync");
                list.setParameter("jobId", "demo.job");
                response = new MockHttpServletResponse();
                servlet.service(list, response);
                assertEquals(200, response.getStatus());
                String content = response.getContentAsString();
                assertFalse(content.contains("测试参数"));
                assertFalse(content.contains("日志内容"));
                json = JacksonUtil.getMapper().readTree(content);
                assertEquals(7, json.get("retentionDays").asInt());
                assertEquals(1, json.get("page").get("total").asInt());
                assertEquals("old", json.get("page").get("records").get(0).get("executionId").asString());
                list.setParameter("page", "0");
                response = new MockHttpServletResponse();
                servlet.service(list, response);
                assertEquals(400, response.getStatus());

                var stats = new MockHttpServletRequest("GET", "/api/schedule/history-stats");
                stats.addHeader("Authorization", auth);
                response = new MockHttpServletResponse();
                servlet.service(stats, response);
                json = JacksonUtil.getMapper().readTree(response.getContentAsString());
                assertEquals(2, json.get("total").asInt());
                assertEquals(1, json.get("success").asInt());
                assertEquals(1, json.get("running").asInt());
                assertEquals("sync", json.get("handlers").get(0).get("handler").asString());

                var cleanup = json(Map.of("retentionDays", 1));
                cleanup.setRequestURI("/api/schedule/history-cleanup");
                cleanup.addHeader("Authorization", auth);
                response = new MockHttpServletResponse();
                servlet.service(cleanup, response);
                assertEquals(409, response.getStatus());
                assertNotNull(history.detail("old"));
                cleanup = json(Map.of("retentionDays", 7));
                cleanup.setRequestURI("/api/schedule/history-cleanup");
                cleanup.addHeader("Authorization", auth);
                response = new MockHttpServletResponse();
                servlet.service(cleanup, response);
                assertEquals(200, response.getStatus());
                assertNull(history.detail("old"));
                assertNotNull(history.detail("open"));
                response = new MockHttpServletResponse();
                servlet.service(detail, response);
                assertEquals(404, response.getStatus());
            }
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 验证暂停与恢复显式提交节点和目标状态，缺省状态和跨站请求不会触发分发中心写入。
     * 已过期节点提示重新读取列表，未启用的历史与分发服务各自独立降级。
     *
     * @throws Exception 真实注册库、调度器或请求序列化失败
     */
    @Test
    void switchesWorkerDispatchOnlyOnConfirmedSameOriginRequests() throws Exception {
        var controller = new ScheduleConsoleController();
        var config = new Config();
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:workers-" + UUID.randomUUID());
        source.setUser("sa");
        try (var connection = source.getConnection();
             var application = new GenericApplicationContext()) {
            application.refresh();
            var beans = application.getDefaultListableBeanFactory();
            var factory = schedulerFactory(application);
            beans.registerDisposableBean("schedulerFactory", factory);
            beans.registerSingleton("schedulerApi", new Easy4jScheduler(factory.getScheduler()));
            var options = config.scheduleOptions(application.getEnvironment());
            var registry = RegistryFactory.createNodeRegistry(
                    new RegistryConfig(), source, options.getNamespace(), 15_000);
            beans.registerSingleton("scheduleRegistry", registry);
            try (var scope = Easy4j.useApplicationContext(application);
                 var history = new JobHistory(source, true, 0, 32, 0);
                 var rpc = config.taskRpc(options, application.getEnvironment());
                 var worker = RegistryFactory.createNodeRegistry(
                    new RegistryConfig(), source, options.getNamespace(), 15_000);
                 DispatchCenter center = config.dispatchCenter(factory.getScheduler(), options, application,
                         config.scheduleHandlers(application), history, rpc)) {
                var response = new MockHttpServletResponse();
                controller.workers(response);
                assertEquals(503, response.getStatus());
                response = new MockHttpServletResponse();
                controller.historyStats(null, null, response);
                assertEquals(503, response.getStatus());
                beans.registerSingleton("center", center);
                worker.start();
                worker.heartbeat(new RegistryNode("worker", "127.0.0.1", 9010, Set.of("report"),
                        Map.of("active", "2", "capacity", "8", "completed", "9", "session", "内部凭据")));
                response = new MockHttpServletResponse();
                controller.setWorkerDispatch(json(Map.of("nodeId", "worker")), response);
                assertEquals(400, response.getStatus());
                var pause = Map.of("nodeId", "worker", "enabled", false);
                var crossSite = json(pause);
                crossSite.addHeader("Sec-Fetch-Site", "cross-site");
                response = new MockHttpServletResponse();
                controller.setWorkerDispatch(crossSite, response);
                assertEquals(415, response.getStatus());
                var snapshot = controller.workers(new MockHttpServletResponse());
                var json = JacksonUtil.getMapper().valueToTree(snapshot).get(0);
                assertTrue(json.get("enabled").asBoolean());
                assertEquals(2, json.get("active").asInt());
                assertEquals(8, json.get("capacity").asInt());
                assertEquals(9, json.get("completed").asInt());
                assertFalse(json.toString().contains("内部凭据"));
                assertTrue(controller.setWorkerDispatch(json(pause), new MockHttpServletResponse()).success());
                assertTrue(registry.discover("report").isEmpty());
                assertFalse(center.workers().get(0).isEnabled());
                var resume = Map.of("nodeId", "worker", "enabled", true);
                assertTrue(controller.setWorkerDispatch(json(resume), new MockHttpServletResponse()).success());
                assertEquals(1, registry.discover("report").size());
                worker.close();
                response = new MockHttpServletResponse();
                controller.setWorkerDispatch(json(pause), response);
                assertEquals(409, response.getStatus());
            }
        }
    }

    /**
     * 读取任务与计划，修改已暂停的 Cron，再触发同一任务两次并取消选中的执行。
     *
     * @throws Exception 调度器准备、请求序列化或测试等待失败
     */
    @Test
    void inspectsSchedulesAndOperatesOnTheSelectedExecution() throws Exception {
        var controller = new ScheduleConsoleController();
        var task = new MethodTask();
        try (var application = new GenericApplicationContext()) {
            application.registerBean(MethodTask.class, () -> task);
            application.refresh();
            SchedulerFactoryBean factory = schedulerFactory(application);
            try (var scope = Easy4j.useApplicationContext(application)) {
                Scheduler scheduler = factory.getScheduler();
                application.getBeanFactory().registerSingleton("scheduleConsoleScheduler", new Easy4jScheduler(scheduler));
                Method method = MethodTask.class.getDeclaredMethod("run", JobExecutionContext.class);
                Easy4jSchedule policy = method.getAnnotation(Easy4jSchedule.class);
                var detail = ScheduleJobProcessor.getJobDetail(DelegatingJob.class, policy, "console-task");
                detail.getJobDataMap().put(ScheduleConstants.JOB_CLASS, MethodTask.class.getName());
                detail.getJobDataMap().put(ScheduleConstants.JOB_CLASS_METHOD, method.getName());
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

                var jobKey = new ScheduleConsoleController.Key(job.getName(), job.getGroup());
                var triggerKey = new ScheduleConsoleController.Key(cron.getKey().getName(), cron.getKey().getGroup());
                var response = new MockHttpServletResponse();
                assertTrue(controller.cron(json(new ScheduleConsoleController.CronRequest(jobKey, triggerKey,
                        "0 0/5 * * * ?")), response).success());
                var replacement = (CronTrigger) scheduler.getTrigger(cron.getKey());
                assertEquals("0 0/5 * * * ?", replacement.getCronExpression());
                assertEquals("UTC", replacement.getTimeZone().getID());
                assertEquals(8, replacement.getPriority());
                assertEquals(end, replacement.getEndTime());
                assertEquals(Trigger.TriggerState.PAUSED, scheduler.getTriggerState(cron.getKey()));

                var firstParams = Map.<String, Object>of("number", 7, "options", Map.of("retry", true));
                assertTrue(controller.trigger(json(new ScheduleConsoleController.TriggerRequest(jobKey, firstParams)),
                        new MockHttpServletResponse()).success());
                Started first = task.starts.poll(10, TimeUnit.SECONDS);
                assertNotNull(first);
                assertEquals(7, first.number());
                assertEquals(Map.of("retry", true), first.options());
                assertTrue(controller.trigger(json(new ScheduleConsoleController.TriggerRequest(jobKey, Map.of("number", 8))),
                        new MockHttpServletResponse()).success());
                Started second = task.starts.poll(10, TimeUnit.SECONDS);
                assertNotNull(second);
                assertEquals(8, second.number());
                assertFalse(scheduler.getJobDetail(job).getJobDataMap().containsKey("number"));
                var running = controller.dashboard();
                assertEquals(2, running.runningCount());
                assertTrue(running.running().stream().allMatch(ScheduleConsoleController.Execution::cancellable));

                var otherNode = new MockHttpServletResponse();
                assertFalse(controller.cancel(json(new ScheduleConsoleController.CancelRequest(first.id(), "wrong-node")),
                        otherNode).success());
                assertEquals(409, otherNode.getStatus());
                assertTrue(controller.cancel(json(new ScheduleConsoleController.CancelRequest(first.id(), running.instanceId())),
                        new MockHttpServletResponse()).success());
                assertEquals(first.id(), task.interruptions.poll(10, TimeUnit.SECONDS));
                assertTrue(controller.cancel(json(new ScheduleConsoleController.CancelRequest(second.id(), running.instanceId())),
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
        var controller = new ScheduleConsoleController();
        try (var application = new GenericApplicationContext()) {
            application.refresh();
            SchedulerFactoryBean factory = schedulerFactory(application);
            try (var scope = Easy4j.useApplicationContext(application)) {
                Scheduler scheduler = factory.getScheduler();
                application.getBeanFactory().registerSingleton("scheduleConsoleScheduler", new Easy4jScheduler(scheduler));
                var job = JobBuilder.newJob(SimpleTask.class).withIdentity("target", "demo").storeDurably().build();
                scheduler.addJob(job, false);
                var key = new ScheduleConsoleController.Key("target", "demo");
                var request = new ScheduleConsoleController.TriggerRequest(key, Map.of(ScheduleConstants.JOB_CLASS, "other"));
                var response = new MockHttpServletResponse();
                assertFalse(controller.trigger(json(request), response).success());
                assertEquals(400, response.getStatus());
                assertTrue(scheduler.getTriggersOfJob(job.getKey()).isEmpty());

                var crossSite = json(new ScheduleConsoleController.TriggerRequest(key, Map.of()));
                crossSite.addHeader("Sec-Fetch-Site", "cross-site");
                response = new MockHttpServletResponse();
                assertFalse(controller.trigger(crossSite, response).success());
                assertEquals(415, response.getStatus());

                var existing = TriggerKey.triggerKey("exists", "demo");
                scheduler.scheduleJob(TriggerBuilder.newTrigger().withIdentity(existing).forJob(job).build());
                var existingKey = new ScheduleConsoleController.Key("exists", "demo");
                response = new MockHttpServletResponse();
                assertFalse(controller.cron(json(new ScheduleConsoleController.CronRequest(
                        new ScheduleConsoleController.Key("other-job", "demo"), existingKey, "0 0/5 * * * ?")), response).success());
                assertEquals(404, response.getStatus());
                assertNull(controller.plan("missing", "demo").state());
                response = new MockHttpServletResponse();
                assertFalse(controller.cron(json(new ScheduleConsoleController.CronRequest(key, existingKey, "invalid")),
                        response).success());
                assertEquals(400, response.getStatus());
                response = new MockHttpServletResponse();
                assertFalse(controller.cron(json(new ScheduleConsoleController.CronRequest(key, existingKey, "0 0/5 * * * ?")),
                        response).success());
                assertEquals(409, response.getStatus());

                /*
                 * 显式初始化延时即使为零仍限制固定间隔。手动构造请求绕过页面也应被服务端拒绝。
                 */
                var delayed = TriggerBuilder.newTrigger()
                        .withIdentity("delayed", "demo")
                        .forJob(job)
                        .usingJobData(ScheduleConstants.DELAY, 0L)
                        .withSchedule(SimpleScheduleBuilder.repeatSecondlyForever(30))
                        .build();
                scheduler.scheduleJob(delayed);
                var schedule = controller.dashboard().triggers().stream()
                        .filter(item -> item.key().name().equals("delayed"))
                        .findFirst().orElseThrow();
                assertEquals(0L, schedule.delayMillis());
                response = new MockHttpServletResponse();
                var change = new ScheduleConsoleController.CronRequest(key, schedule.key(), "0 0/5 * * * ?");
                assertTrue(controller.cron(json(change), response).message().contains("delay"));
                assertEquals(409, response.getStatus());
                assertFalse(new Easy4jScheduler(scheduler).replaceCronTrigger(delayed.getKey(), change.expression()));
                assertTrue(scheduler.getTrigger(delayed.getKey()) instanceof SimpleTrigger);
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
        properties.setProperty("org.quartz.threadPool.class", Easy4jScheduleThreadPool.class.getName());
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
        @Easy4jSchedule(name = "console-task", group = "demo", printLog = false)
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
