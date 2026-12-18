package io.github.lbkones.schedule;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.dispatchfixture.DispatchFixtures;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.quartz.JobDataMap;
import org.quartz.Scheduler;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 在显式提供的独立测试库上，用两个 Spring 容器和真实 RPC 端口核对中心与 Worker。
 * 对同一数据库分别验证 JDBC 和 Nacos 发现，使用随机调度域隔离各次历史，供运行后复查。
 */
class DispatchBackendTest {

    private static final String JOB = "daily";
    private static final String GROUP = "orders";
    private static final String HANDLER = "order.sync";
    private static final String WORKER = "real-worker";
    private static final String CENTER = "real-center";
    private static final String NACOS_ADDRESS = "EASY4J_TEST_NACOS";
    private static final String FUTURE_CRON = "0 0 8 1 1 ? 2099";
    private static final Duration WAIT = Duration.ofSeconds(15);
    private static final int MAX_CONNECTIONS = 10;
    private static final int HEARTBEAT_MILLIS = 2000;
    private static final Duration PAUSE_CHECK_DELAY = Duration.ofMillis(HEARTBEAT_MILLIS).plusMillis(500);
    private static final int EXPECTED_EXECUTIONS = 3;
    private static final int EXPECTED_REMOTE_EXECUTIONS = 2;

    /**
     * 确认远程受理、单次参数覆盖、停发时本机回退及恢复后再次远程执行。
     * Nacos 模式下 Worker 不持有数据源，日志与终态只能通过中心 RPC 接口落库。
     *
     * @param prefix 测试库的环境变量前缀，未设置对应 URL 时跳过
     * @param backend 本轮启用的注册中心，使用 Nacos 时需要额外提供 Naming 地址
     * @throws Exception 启动、任务调度或等待回传失败
     */
    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({"EASY4J_TEST_MYSQL,JDBC", "EASY4J_TEST_POSTGRES,JDBC",
            "EASY4J_TEST_MYSQL,NACOS", "EASY4J_TEST_POSTGRES,NACOS"})
    void dispatchesAndResumes(String prefix, RegisterType backend) throws Exception {
        String url = System.getenv(prefix + "_URL");
        assumeTrue(StrUtil.isNotBlank(url));
        boolean nacos = backend == RegisterType.NACOS;
        String address = System.getenv(NACOS_ADDRESS);
        assumeTrue(!nacos || StrUtil.isNotBlank(address));
        HikariConfig pool = new HikariConfig();
        pool.setJdbcUrl(url);
        pool.setUsername(System.getenv(prefix + "_USER"));
        pool.setPassword(System.getenv(prefix + "_PASSWORD"));
        pool.setMaximumPoolSize(MAX_CONNECTIONS);
        String namespace = "integration-" + UUID.randomUUID();
        Map<String, Object> options = new HashMap<>();
        options.put("easy4j.schedule.namespace", namespace);
        options.put("easy4j.schedule.heartbeat-millis", HEARTBEAT_MILLIS);
        if (nacos) {
            options.put("easy4j.schedule.register-type", backend.name());
            options.put("easy4j.nacos-url", address);
            options.put("easy4j.nacos-group", "JOBS_" + UUID.randomUUID());
        }
        Map<String, Object> settings = new HashMap<>(options);
        settings.put("easy4j.schedule.node-id", CENTER);
        options.put("easy4j.schedule.node-id", WORKER);
        /*
         * 仅使用专用测试库。中心通过正式环境处理器检测并初始化 Quartz 表，
         * 单中心不需要集群锁，Worker 沿用生产待机设置。
         */
        settings.put(SysConstant.DB_URL_STR, url);
        settings.put(SysConstant.DB_USER_NAME, pool.getUsername());
        settings.put(SysConstant.DB_USER_PASSWORD, pool.getPassword());
        settings.put("spring.quartz.properties.org.quartz.jobStore.isClustered", false);
        settings.put("spring.quartz.properties.org.quartz.scheduler.instanceName", namespace);
        try (var source = new HikariDataSource(pool);
             var app = DispatchIntegrationTest.application(ScheduleConstants.CENTER_ROLE, source, settings)) {
            Scheduler scheduler = app.getBean(Scheduler.class);
            assertThat(scheduler.getMetaData().isJobStoreSupportsPersistence()).isTrue();
            /*
             * 扫描夹具会自动注册一个周期任务。这里只执行后续动态任务，先移除同一测试调度器内的
             * 夹具任务，避免慢速联调期间意外触发或在持久化库中遗留触发器。
             */
            assertThat(scheduler.deleteJob(DispatchIntegrationTest.KEY)).isTrue();
            var center = app.getBean(DispatchCenter.class);
            var api = app.getBean(Easy4jScheduler.class);
            var history = app.getBean(JobHistory.class);
            var local = app.getBean(DispatchFixtures.class);
            /*
             * 各进程独立拥有连接池。Worker 退出时关闭自身数据源，中心仍需查询注册库确认节点已经注销。
             */
            try (var workerSource = nacos ? null : new HikariDataSource(pool);
                 var worker = DispatchIntegrationTest.application(ScheduleConstants.WORKER_ROLE, workerSource, options)) {
                var remote = worker.getBean(DispatchFixtures.class);
                await().atMost(WAIT).until(() -> center.workers().size() == 1);
                var defaults = new JobDataMap();
                defaults.put("id", "默认日期");
                defaults.put("options", Map.of("retry", true));
                api.scheduleJob(new JobInfo().setJobName(JOB).setJobGroup(GROUP)
                        .setHandler(HANDLER).setDispatch(true)
                        .setJobDataMap(defaults).setCronTab(FUTURE_CRON));
                try {
                    var once = new JobDataMap();
                    once.put("id", "本次覆盖");
                    api.startJob(JOB, GROUP, once);
                    verifyExecution(history, remote, WORKER, "本次覆盖");
                    assertThat(local.received).isEmpty();
                    try {
                        center.setEnabled(WORKER, false);
                        /*
                         * 等待超过一轮心跳，再确认节点续约没有冲掉停发策略。
                         */
                        await().atMost(WAIT)
                                .pollDelay(PAUSE_CHECK_DELAY)
                                .until(() -> !center.workers().get(0).isEnabled());
                        api.startJob(JOB, GROUP);
                        verifyExecution(history, local, CENTER, "默认日期");
                        assertThat(remote.received).isEmpty();
                    } finally {
                        center.setEnabled(WORKER, true);
                    }
                    await().atMost(WAIT).until(() -> center.workers().get(0).isEnabled());
                    api.startJob(JOB, GROUP);
                    verifyExecution(history, remote, WORKER, "默认日期");
                    assertThat(local.received).isEmpty();
                    assertThat(history.stats(null, null).getSuccess()).isEqualTo(EXPECTED_EXECUTIONS);
                    assertThat(history.page(GROUP + "." + JOB, HANDLER, WORKER,
                            JobExecutionDetail.SUCCESS, null, null, 1, EXPECTED_EXECUTIONS).getTotal())
                            .isEqualTo(EXPECTED_REMOTE_EXECUTIONS);
                } finally {
                    api.deleteJob(JOB, GROUP);
                }
            }
            await().atMost(WAIT).until(() -> center.workers().isEmpty());
        }
    }

    /**
     * 根据实际执行节点捕获的流水号，在中心等待对应的异步回写，防止误把其他执行判为成功。
     *
     * @param history 中心的历史查询入口
     * @param endpoint 预期收到本次触发的处理器实例
     * @param node 执行节点编号
     * @param expected 预期合并后传入处理器的业务参数
     * @throws InterruptedException 等待处理器接收期间被中断
     */
    private static void verifyExecution(JobHistory history, DispatchFixtures endpoint,
                                        String node, String expected) throws InterruptedException {
        String id = endpoint.received.poll(WAIT.toSeconds(), TimeUnit.SECONDS);
        assertThat(id).isNotBlank();
        await().atMost(WAIT).untilAsserted(() -> {
            var detail = history.detail(id);
            assertThat(detail).isNotNull();
            assertThat(detail.getStatus()).isEqualTo(JobExecutionDetail.SUCCESS);
            assertThat(detail.getHandler()).isEqualTo(HANDLER);
            assertThat(detail.getWorkerId()).isEqualTo(node);
            assertThat(detail.isDispatched()).isEqualTo(WORKER.equals(node));
            assertThat(detail.getReceivedAt()).isNotNull();
            assertThat(detail.getFinishedAt()).isNotNull();
            assertThat(detail.getParameters()).contains(expected, "\"retry\":true");
            assertThat(detail.getExecutionLog()).contains("订单 " + expected);
        });
    }
}
