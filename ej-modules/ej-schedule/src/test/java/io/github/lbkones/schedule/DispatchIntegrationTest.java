package io.github.lbkones.schedule;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.dispatchfixture.DispatchFixtures;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.configapi.ConfigCenterFactory;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.time.SystemClock;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SimpleTrigger;
import org.quartz.TriggerKey;
import org.springframework.boot.quartz.autoconfigure.QuartzAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertiesPropertySource;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

/**
 * 在真实 Quartz 调度器、独立 RPC 监听端口和共享 H2 注册库之间验证端到端行为。
 * 不依赖外部应用，容器关闭时同时验证节点注销。
 */
class DispatchIntegrationTest {

    static final JobKey KEY = JobKey.jobKey("DispatchFixtures_startorders", "test");

    /**
     * 模拟无数据库 Worker。只替换工厂的客户端创建，验证统一配置绑定、Nacos 专用连接、
     * 命名空间和三倍心跳租约均传到注册模块，关闭建表不应误伤 Nacos。
     */
    @Test
    void createsNacosWorkersWithoutJdbc() {
        var settings = Map.<String, Object>of(
                "easy4j.disabled.db.autoddl", "true",
                "easy4j.schedule.register-type", "nacos",
                "easy4j.schedule.namespace", "tasks",
                "easy4j.schedule.heartbeat-millis", "2000",
                "easy4j.schedule.registry-nacos.group", "jobs",
                "easy4j.schedule.registry-nacos.server-addr", "hello:8848@user:pwd");
        var nodes = mock(Registry.class);
        try (var factory = mockStatic(RegistryFactory.class)) {
            factory.when(() -> RegistryFactory.createNodeRegistry(any(RegistryConfig.class),
                    isNull(), eq("tasks"), eq(6000L))).thenAnswer(call -> {
                RegistryConfig options = call.getArgument(0);
                assertThat(options.getRegisterType()).isEqualTo(RegisterType.NACOS);
                assertThat(options.getRegistryNacos().getGroup()).isEqualTo("jobs");
                assertThat(options.getRegistryNacos().resolveConnection().username()).isEqualTo("user");
                return nodes;
            });
            try (var app = application("WORKER", null, settings)) {
                assertThat(app.getBeansOfType(DataSource.class)).isEmpty();
                assertThat(app.getBean(Registry.class)).isSameAs(nodes);
                verify(nodes).start();
                verify(nodes, atLeastOnce()).heartbeat(any(RegistryNode.class));
            }
            verify(nodes, atLeastOnce()).close();
        }
    }

    /**
     * 分发周期任务时，本次触发参数覆盖同名默认值。嵌套内容应保留，内部路由信息不能泄漏给处理器。
     *
     * @throws Exception 启动容器、调度或等待 Worker 失败
     */
    @Test
    void forwardsMergedParametersWithoutOverwritingDefaults() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:params_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var app = application("CENTER", source, Map.of());
             var worker = application("WORKER", source, Map.of())) {
            var api = app.getBean(Easy4jScheduler.class);
            var defaults = new JobDataMap();
            defaults.put("id", "default");
            defaults.put("options", Map.of("retry", true));
            api.scheduleJob(new JobInfo().setJobGroup("orders").setJobName("daily")
                    .setCronTab("0 0 8 1 1 ? 2099").setHandler("order.sync")
                    .setDispatch(true).setJobDataMap(defaults));
            assertThat(app.getBean(DispatchCenter.class).workers()).hasSize(1);
            var once = new JobDataMap();
            once.put("id", "override");
            api.startJob("daily", "orders", once);
            var remote = worker.getBean(DispatchFixtures.class).received;
            String id = remote.poll(10, TimeUnit.SECONDS);
            assertThat(id).isNotBlank();
            var history = app.getBean(JobHistory.class);
            await().untilAsserted(() -> {
                var row = history.detail(id);
                assertThat(row).isNotNull();
                assertThat(row.getExecutionLog()).contains("订单 override");
                assertThat(row.getParameters()).contains("\"retry\":true").doesNotContain("order.sync");
            });
            assertThat(defaults.getString("id")).isEqualTo("default");
            api.startJob("daily", "orders");
            String second = remote.poll(10, TimeUnit.SECONDS);
            assertThat(second).isNotBlank();
            await().untilAsserted(() -> {
                var row = history.detail(second);
                assertThat(row).isNotNull();
                assertThat(row.getExecutionLog()).contains("订单 default");
            });
        }
    }

    /**
     * 从正常调度入口发起请求，检查回传、热切换、停发、日志绑定和启动延时。
     *
     * @throws Exception 容器、调度器或线程等待异常
     */
    @Test
    void routesOverRpcAndFallsBackOnlyForMissingWorkers() throws Exception {
        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:dispatch_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        long before = SystemClock.now();
        try (var app = application("CENTER", dataSource, Map.of())) {
            var center = app.getBean(DispatchCenter.class);
            var scheduler = app.getBean(Scheduler.class);
            var local = app.getBean(DispatchFixtures.class).received;
            var history = app.getBean(JobHistory.class);
            SimpleTrigger trigger = (SimpleTrigger) scheduler.getTrigger(
                    TriggerKey.triggerKey(ScheduleJobProcessor.getTriggerName(KEY.getName()), KEY.getGroup()));
            assertThat(trigger.getStartTime().getTime()).isBetween(before + 60000, SystemClock.now() + 60000);
            assertThat(trigger.getRepeatInterval()).isEqualTo(60000);
            assertThat(trigger.getRepeatCount()).isEqualTo(SimpleTrigger.REPEAT_INDEFINITELY);
            var params = new JobDataMap();
            params.put("id", "A12");
            try (var worker = application("WORKER", dataSource, Map.of())) {
                assertThat(worker.getBeansOfType(JobDetail.class)).isEmpty();
                assertThat(worker.getBeansOfType(ScheduleJobStart.class)).isEmpty();
                assertThat(worker.getBean(Scheduler.class).isStarted()).isFalse();
                var remote = worker.getBean(DispatchFixtures.class).received;
                assertThat(center.workers()).hasSize(1);
                String nodeId = center.workers().get(0).getNodeId();
                scheduler.triggerJob(KEY, params);
                String id = remote.poll(10, TimeUnit.SECONDS);
                assertThat(id).isNotBlank();
                assertThat(local).isEmpty();
                await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
                    var row = history.detail(id);
                    assertThat(row).isNotNull();
                    assertThat(row.getStatus()).isEqualTo("SUCCESS");
                    assertThat(row.isDispatched()).isTrue();
                    assertThat(row.getWorkerId()).isEqualTo(nodeId);
                    assertThat(row.getExecutionLog()).contains("订单 A12");
                    assertThat(row.getParameters()).isEqualTo("{\"id\":\"A12\"}");
                    assertThat(row.getReceivedAt()).isNotNull();
                });

                /*
                 * 心跳不得悄悄解除停发。中心有同名处理器时应优先执行处理器。
                 */
                center.setEnabled(nodeId, false);
                scheduler.triggerJob(KEY, params);
                String fallback = local.poll(5, TimeUnit.SECONDS);
                assertThat(fallback).isNotNull().isNotEqualTo("original");
                await().untilAsserted(() -> assertThat(history.detail(fallback).isDispatched()).isFalse());
                assertThat(center.workers().get(0).isEnabled()).isFalse();
                center.setEnabled(nodeId, true);
                /*
                 * 同一处理器承接多条独立定义，调度器继续接收触发，不等待每个远端结果。
                 */
                var api = app.getBean(Easy4jScheduler.class);
                for (int index = 0; index < 32; index++) {
                    api.scheduleTempJob(new JobInfo()
                            .setJobGroup("batch")
                            .setJobName("order-" + index)
                            .setHandler("order.sync")
                            .setDispatch(true)
                            .setJobDataMap(params));
                }
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                    assertThat(remote).hasSize(32);
                    assertThat(new HashSet<>(remote)).hasSize(32);
                    assertThat(history.page(null, "order.sync", nodeId, "SUCCESS", null, null, 1, 5)
                            .getTotal()).isEqualTo(33);
                });
                remote.clear();
                assertThat(params.keySet()).containsExactly("id");
                ConfigCenterFactory.replace(app.getEnvironment(), Set.of(), Map.of(KEY + ".handler", "order.fail"));
                await().until(() -> center.handler(KEY).equals("order.fail"));
                scheduler.triggerJob(KEY, params);
                await().untilAsserted(() -> {
                    var rows = history.page(KEY.toString(), "order.fail", nodeId, "FAILED", null, null, 1, 5);
                    assertThat(rows.getTotal()).isOne();
                    assertThat(history.detail(rows.getRecords().get(0).getExecutionId()).getExecutionLog())
                            .contains("订单执行失败");
                    assertThat(center.workers().get(0).getFailed()).isOne();
                });

                ConfigCenterFactory.replace(app.getEnvironment(), Set.of(), Map.of(KEY + ".dispatch", "false"));
                await().until(() -> !center.isDispatch(KEY));
                scheduler.triggerJob(KEY, params);
                assertThat(local.poll(5, TimeUnit.SECONDS)).isEqualTo("original");
                assertThat(remote).isEmpty();
            }
            assertThat(center.workers()).isEmpty();
            ConfigCenterFactory.replace(app.getEnvironment(), Set.of(KEY + ".dispatch"),
                    Map.of(KEY + ".handler", "absent"));
            await().until(() -> center.isDispatch(KEY) && center.handler(KEY).equals("absent"));
            scheduler.triggerJob(KEY, params);
            assertThat(local.poll(5, TimeUnit.SECONDS)).isEqualTo("original");
        }
    }

    /**
     * 即使中心也有同名处理器，强制远端的临时任务也只能等待至超时。周期任务的本次触发
     * 直接被拒绝，不改写后续计划，手工传入的内部键不能覆盖任务定义。
     *
     * @throws Exception 启动中心、调度或查询异步结果失败
     */
    @Test
    void refusesLocalFallbackAndPreservesCronWhenWorkerOnly() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:remote_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var app = application("CENTER", source, Map.of("easy4j.schedule.timeout-millis", "850"))) {
            var api = app.getBean(Easy4jScheduler.class);
            var history = app.getBean(JobHistory.class);
            var job = new JobInfo().setJobGroup("remote").setJobName("once").setWorkerOnly(true);
            assertThatIllegalArgumentException().isThrownBy(() -> api.scheduleTempJob(job));
            job.setHandler("order.sync").setCronTab("0 0 8 1 1 ? 2099");
            assertThatIllegalArgumentException().isThrownBy(() -> api.scheduleJob(job));
            api.scheduleTempJob(job.setDispatch(true));
            api.scheduleJob(job.setJobName("periodic"));
            var trigger = TriggerKey.triggerKey("periodic", "remote");
            var next = api.getScheduler().getTrigger(trigger).getNextFireTime();
            var params = new JobDataMap();
            params.put(ScheduleConstants.WORKER_ONLY, false);
            api.startJob("periodic", "remote", params);
            await().untilAsserted(() -> {
                assertThat(history.stats(null, null).getRejected()).isEqualTo(2);
                assertThat(api.checkJobExists(JobKey.jobKey("once", "remote"))).isFalse();
                assertThat(api.getScheduler().getTrigger(trigger).getNextFireTime()).isEqualTo(next);
                assertThat(app.getBean(DispatchFixtures.class).received).isEmpty();
            });
        }
    }

    /**
     * 两个单槽节点各承接一条任务。全满时不得转到中心重复运行，迟到的成功回调不得覆盖超时。
     *
     * @throws Exception 调度、RPC 或等待异步结果失败
     */
    @Test
    void spreadsWorkAndProtectsTimeoutFromLateCompletion() throws Exception {
        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:pressure_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var settings = Map.<String, Object>of("easy4j.schedule.worker-threads", "1");
        try (var app = application("CENTER", dataSource, Map.of("easy4j.schedule.timeout-millis", "3500"));
             var first = application("WORKER", dataSource, settings);
             var second = application("WORKER", dataSource, settings)) {
            var api = app.getBean(Easy4jScheduler.class);
            var history = app.getBean(JobHistory.class);
            var center = app.getBean(DispatchCenter.class);
            var left = first.getBean(DispatchFixtures.class);
            var right = second.getBean(DispatchFixtures.class);
            assertThat(center.workers()).hasSize(2);
            try {
                for (int index = 1; index <= 2; index++) {
                    api.scheduleTempJob(new JobInfo()
                            .setJobName("hold-" + index)
                            .setJobGroup("pressure")
                            .setHandler("order.hold")
                            .setDispatch(true));
                }
                await().until(() -> left.received.size() == 1 && right.received.size() == 1);
                await().until(() -> center.workers().stream().filter(worker -> worker.getActive() == 1).count() == 2);
                api.scheduleTempJob(new JobInfo()
                        .setJobName("busy")
                        .setJobGroup("pressure")
                        .setDispatch(true)
                        .setHandler("order.sync"));
                await().until(() -> history.stats(null, null).getRejected() == 1);
                assertThat(app.getBean(DispatchFixtures.class).received).isEmpty();
                await().until(() -> history.stats(null, null).getTimeout() == 2);
            } finally {
                left.release.countDown();
                right.release.countDown();
            }
            await().until(() -> center.workers().stream().filter(worker -> worker.getCompleted() == 1).count() == 2);
            assertThat(history.detail(left.received.element()).getStatus()).isEqualTo("TIMEOUT");
            assertThat(history.detail(right.received.element()).getStatus()).isEqualTo("TIMEOUT");

            /*
             * 按同一动态定义键替换周期任务，验证后续调用能使用更新后的路由。
             */
            var definition = new JobInfo()
                    .setJobGroup("pressure")
                    .setJobName("daily")
                    .setCronTab("0 0 8 1 1 ? 2099")
                    .setHandler("order.fail");
            api.scheduleJob(definition);
            api.scheduleJob(definition.setHandler("order.sync"));
            var registered = api.getAllJobs().stream()
                    .filter(info -> "pressure".equals(info.getJobGroup()) && "daily".equals(info.getJobName()))
                    .findFirst().orElseThrow();
            assertThat(registered.getJobClass()).isNull();
            assertThat(registered.getHandler()).isEqualTo("order.sync");
            assertThat(registered.isDispatch()).isFalse();
            api.startJob("daily", "pressure");
            await().until(() -> history.page("pressure.daily", "order.sync", null,
                    "SUCCESS", null, null, 1, 10).getTotal() == 1);
        }
    }

    /**
     * 模拟两个服务的真实自动配置，使用独立的 Spring 环境及回环地址。
     *
     * @param role 节点角色
     * @param dataSource 共享注册和历史数据源，无库的 Nacos Worker 传空
     * @param overrides 当前容器需要覆盖的调度参数
     * @return 已启动的应用容器，调用方负责关闭
     */
    static AnnotationConfigApplicationContext application(
            String role, DataSource dataSource, Map<String, Object> overrides) {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("dispatch", Map.of(
                "easy4j.schedule.role", role,
                "easy4j.schedule.host", "127.0.0.1",
                "easy4j.schedule.port", "0",
                "easy4j.rpc.server.bind-address", "127.0.0.1",
                "easy4j.schedule.heartbeat-millis", "500",
                "easy4j.schedule.timeout-millis", "10000",
                "spring.quartz.scheduler-name", "test-" + role + UUID.randomUUID(),
                "spring.quartz.auto-startup", "false"
        )));
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("overrides", overrides));
        if (ScheduleConstants.WORKER_ROLE.equals(role) || overrides.containsKey(SysConstant.DB_URL_STR)) {
            /*
             * 复用启动时的环境处理器。中心依据真实数据源探测表并选择对应方言，Worker 强制使用待机内存模式。
             */
            var processor = new Environment();
            processor.configEnvironment = context.getEnvironment();
            try (var ignored = Easy4j.useEnvironment(context.getEnvironment())) {
                context.getEnvironment().getPropertySources().addLast(
                        new PropertiesPropertySource("schedule-defaults", processor.getProperties()));
                processor.handlerEnvironMent(context.getEnvironment(), null);
            }
        }
        if (dataSource != null) {
            context.registerBean(DataSource.class, () -> dataSource);
        }
        context.register(DispatchFixtures.class, QuartzAutoConfiguration.class, Config.class);
        try (var ignored = Easy4j.useEnvironment(context.getEnvironment())) {
            context.refresh();
            return context;
        }
    }
}
