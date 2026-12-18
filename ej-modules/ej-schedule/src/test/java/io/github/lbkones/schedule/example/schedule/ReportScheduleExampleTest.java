package io.github.lbkones.schedule.example.schedule;

import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.dbaccess.orm.mapper.OrmMapperScan;
import io.github.lbkones.schedule.Config;
import io.github.lbkones.schedule.Easy4jScheduler;
import io.github.lbkones.schedule.EnableEasy4jSchedule;
import io.github.lbkones.schedule.JobInfo;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.schedule.history.JobHistory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quartz.CronTrigger;
import org.quartz.JobDataMap;
import org.quartz.JobKey;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.quartz.autoconfigure.QuartzAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.time.Duration;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 可直接运行的业务示例。两个独立 Spring Boot 容器通过真实 TCP 端口通信，
 * 共享本次用例的 H2 业务库和 JDBC 注册表。关闭中心再启动可验证成功标记独立于调度器。
 */
class ReportScheduleExampleTest {
    private static final String FUTURE_CRON = "0 0 8 1 1 ? 2099";
    private static final String WORKER = "WORKER";
    private static final String CENTER = ScheduleConstants.CENTER_ROLE;
    private static final String JDBC = "jdbc";
    private static final String MEMORY = "memory";
    private static final String DAY = "2026-12-15";
    private static final Duration WAIT = Duration.ofSeconds(15);
    private final JdbcDataSource source = new JdbcDataSource();
    private final String schedulerName = "report-" + UUID.randomUUID();
    private String store = MEMORY;
    private IDBAccess database;

    /**
     * 只为测试组装必要组件。正常项目中的 ORM、事务管理器与调度自动装配由 Starter 提供。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableEasy4jSchedule
    @OrmMapperScan(basePackageClasses = ReportPlanMapper.class)
    @EnableTransactionManagement
    @Import({QuartzAutoConfiguration.class, Config.class, ReportPlanLoader.class, DailyReports.class})
    static class ReportApplication {
    }

    /**
     * 创建示例所需的两张业务表。使用独立内存库，不读取开发机上的业务数据源。
     */
    @BeforeEach
    void createSchema() {
        source.setURL("jdbc:h2:mem:plans_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        for (Class<?> type : new Class<?>[]{ReportPlan.class, ReportOutput.class}) {
            try (DynamicDDL ddl = new DynamicDDL(source, null, type)) {
                ddl.autoDDLByJavaClass(true);
            }
        }
        database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
    }

    /**
     * 初始化 Quartz 自带的 H2 测试表。每个用例只执行一次，中心重启沿用原数据。
     */
    private void useJdbcStore() {
        store = JDBC;
        new ResourceDatabasePopulator(new ClassPathResource("org/quartz/impl/jdbcjobstore/tables_h2.sql"))
                .execute(source);
    }

    /**
     * 通过正式的 Spring Boot 入口运行加载组件。测试使用系统分配的端口和独立的调度器名称，
     * 避免两个容器在同一主机上启动时相互占用资源。
     *
     * @param role CENTER 或 WORKER
     * @return 已启动的容器，由用例负责关闭
     */
    private ConfigurableApplicationContext start(String role) {
        boolean jdbc = CENTER.equals(role) && JDBC.equals(store);
        return new SpringApplicationBuilder(ReportApplication.class)
                .web(WebApplicationType.NONE)
                .registerShutdownHook(false)
                .initializers(context -> {
                    var beans = context.getBeanFactory();
                    beans.registerSingleton("dataSource", source);
                    beans.registerSingleton("transactionManager", new DataSourceTransactionManager(source));
                    beans.registerSingleton("dbAccess", OrmFactory.getInternal(source,
                            config -> config.setInTransaction(true).setPrintSqlIs(false)));
                })
                .run("--spring.quartz.job-store-type=" + (CENTER.equals(role) ? store : MEMORY),
                        "--spring.datasource.url=" + source.getURL(),
                        "--spring.quartz.scheduler-name=" + schedulerName + role,
                        jdbc ? "--spring.quartz.properties.org.quartz.jobStore.isClustered=false"
                                : "--spring.quartz.properties.org.quartz.threadPool.threadCount=4",
                        "--spring.quartz.jdbc.initialize-schema=never",
                        "--spring.quartz.auto-startup=false",
                        "--easy4j.schedule.role=" + role,
                        "--easy4j.schedule.node-id=" + role,
                        "--easy4j.schedule.heartbeat-millis=300",
                        "--easy4j.schedule.timeout-millis=15000",
                        "--easy4j.schedule.host=127.0.0.1",
                        "--easy4j.schedule.port=0",
                        "--easy4j.rpc.server.bind-address=127.0.0.1");
    }

    /**
     * 从注解入口补跑，核对分区、父批次、覆盖的日期，以及两次子任务均由 Worker 执行。
     *
     * @throws Exception 手动触发失败
     */
    @Test
    void parentSubmitsTwoIndependentChildren() throws Exception {
        try (var worker = start(WORKER); var center = start(CENTER)) {
            assertThat(worker.getBeansOfType(ReportPlanLoader.class)).isEmpty();
            var params = new JobDataMap();
            params.put(ReportHandler.DATE, DAY);
            center.getBean(Easy4jScheduler.class).startJob("DailyReports_splitDaily", DailyReports.GROUP, params);
            var history = center.getBean(JobHistory.class);
            await().atMost(WAIT).untilAsserted(() -> {
                var rows = database.query(WhereBuild.get(), ReportOutput.class);
                assertThat(rows).extracting(ReportOutput::getRegion).containsExactlyInAnyOrder("east", "west");
                assertThat(rows.get(0).getBatchId()).isNotBlank().isEqualTo(rows.get(1).getBatchId());
                for (ReportOutput row : rows) {
                    assertThat(row.getBusinessDate()).isEqualTo(DAY);
                    var detail = history.detail(row.getExecutionId());
                    assertThat(detail).isNotNull();
                    assertThat(detail.getWorkerId()).isEqualTo(WORKER);
                    assertThat(detail.getExecutionLog()).contains(row.getRegion(), DAY);
                    assertThat(detail.getParameters()).doesNotContain("easy4jSchedule");
                }
            });
        }
    }

    /**
     * ONCE 行先等节点上线，故意让另一行在领取后失败并回滚。修正失败行并插入新行后重启中心，
     * 已成功的行不再派发，失败行与新增行得到处理，周期行仍能多次触发。
     *
     * @param storeType Quartz 存储方式，分别验证从零加载和已有持久触发器的情况
     * @throws Exception 读写业务表、启动容器或调用调度器失败
     */
    @ParameterizedTest
    @ValueSource(strings = {MEMORY, JDBC})
    void recoversOnlyUnfinishedPlansAndKeepsCron(String storeType) throws Exception {
        if (JDBC.equals(storeType)) {
            useJdbcStore();
        }
        database.save(once(1L, "east", DAY), ReportPlan.class);
        database.save(once(2L, "west", "invalid-date"), ReportPlan.class);
        database.save(ReportPlan.builder().planId(3L).region("north")
                .runMode(ReportPlan.CRON).cronExpression(FUTURE_CRON).build(), ReportPlan.class);
        String first;
        try (var center = start(CENTER)) {
            var api = center.getBean(Easy4jScheduler.class);
            var history = center.getBean(JobHistory.class);
            assertThat(api.getScheduler().getMetaData().isJobStoreSupportsPersistence())
                    .isEqualTo(JDBC.equals(store));
            var plans = center.getBean(ReportPlanMapper.class);
            TriggerKey pending = TriggerKey.triggerKey("1", ReportPlanLoader.GROUP);
            await().atMost(WAIT).untilAsserted(() -> {
                var retry = api.getScheduler().getTrigger(pending);
                assertThat(retry).isNotNull();
                assertThat(retry.getJobDataMap()).containsKey(ScheduleConstants.WAIT_SINCE);
            });
            assertThat(api.getAllJobs().stream().filter(JobInfo::isWorkerOnly)).hasSize(3);
            assertThat(database.query(WhereBuild.get(), ReportOutput.class)).isEmpty();
            try (var worker = start(WORKER)) {
                await().atMost(WAIT).untilAsserted(() -> {
                    var row = plans.queryByPrimaryKey(1L);
                    assertThat(row.getCompletedExecution()).isNotBlank();
                    var detail = history.detail(row.getCompletedExecution());
                    assertThat(detail).isNotNull();
                    assertThat(detail.getWorkerId()).isEqualTo(WORKER);
                    assertThat(detail.getStatus()).isEqualTo(JobExecutionDetail.SUCCESS);
                    assertThat(detail.getParameters()).doesNotContain("easy4jSchedule");
                    assertThat(history.page("report-plan.2", null, WORKER, JobExecutionDetail.FAILED,
                            null, null, 1, 10).getTotal()).isEqualTo(1);
                });
                first = plans.queryByPrimaryKey(1L).getCompletedExecution();
                assertThat(plans.queryByPrimaryKey(2L).getCompletedExecution()).isNull();
                plans.updateById(ReportPlan.builder().planId(2L).businessDate(DAY).build(), true);
                plans.save(once(4L, "south", DAY));
            }
        }
        try (var worker = start(WORKER); var center = start(CENTER)) {
            var api = center.getBean(Easy4jScheduler.class);
            var history = center.getBean(JobHistory.class);
            var cron = JobKey.jobKey("3", ReportPlanLoader.GROUP);
            api.startJobNow(cron);
            api.startJobNow(cron);
            await().atMost(WAIT).untilAsserted(() -> {
                var rows = database.query(WhereBuild.get(), ReportOutput.class);
                assertThat(rows).extracting(ReportOutput::getPlanId)
                        .containsExactlyInAnyOrder(1L, 2L, 3L, 3L, 4L);
                for (var row : rows) {
                    var detail = history.detail(row.getExecutionId());
                    assertThat(detail).isNotNull();
                    assertThat(detail.getWorkerId()).isEqualTo(WORKER);
                    assertThat(detail.getStatus()).isEqualTo(JobExecutionDetail.SUCCESS);
                }
                assertThat(api.getScheduler().getTriggersOfJob(cron)).hasSize(1);
            });
            assertThat(history.page("report-plan.1", null, null, null, null, null, 1, 10).getTotal()).isEqualTo(1);
            assertThat(center.getBean(ReportPlanMapper.class).queryByPrimaryKey(1L)
                    .getCompletedExecution()).isEqualTo(first);
        }
    }

    /**
     * 跨过 200 行分页边界。第一页末尾的无效 Cron 不得阻断下一页，
     * 已完成行不得生成新触发器，各周期计划的参数只归属当前主键。
     *
     * @throws Exception 加载中心或读取调度存储失败
     */
    @Test
    void readsPastAnInvalidPlanAtThePageBoundary() throws Exception {
        int total = 205;
        var rows = LongStream.rangeClosed(1, total).mapToObj(id -> ReportPlan.builder()
                .planId(id)
                .runMode(ReportPlan.CRON)
                .region("region-" + id)
                .cronExpression(id == 200 ? "invalid" : FUTURE_CRON)
                .build()).toList();
        database.save(rows, ReportPlan.class);
        var finished = once(206L, "done", DAY);
        finished.setCompletedExecution("previous-run");
        database.save(finished, ReportPlan.class);
        try (var center = start(CENTER)) {
            var engine = center.getBean(Easy4jScheduler.class).getScheduler();
            var keys = engine.getJobKeys(GroupMatcher.jobGroupEquals(ReportPlanLoader.GROUP));
            assertThat(keys).hasSize(total - 1)
                    .doesNotContain(JobKey.jobKey("200", ReportPlanLoader.GROUP),
                            JobKey.jobKey("206", ReportPlanLoader.GROUP));
            for (var key : keys) {
                assertThat(engine.getJobDetail(key).getJobDataMap().getString(ReportHandler.REGION))
                        .isEqualTo("region-" + key.getName());
            }
        }
    }

    /**
     * JDBC 存储保留上一次等待中的任务。在新一轮启动前分别切换模式、删除计划和修改参数，
     * 断言旧触发器不会先行派发，同一主键只有一个有效定义。
     *
     * @throws Exception 存储初始化、计划更新或等待 RPC 执行失败
     */
    @Test
    void reloadsPendingJdbcPlansBeforeDispatch() throws Exception {
        useJdbcStore();
        database.save(once(1L, "east", DAY), ReportPlan.class);
        database.save(once(2L, "west", DAY), ReportPlan.class);
        database.save(once(3L, "old", DAY), ReportPlan.class);
        var first = TriggerKey.triggerKey("1", ReportPlanLoader.GROUP);
        try (var center = start(CENTER)) {
            var engine = center.getBean(Easy4jScheduler.class).getScheduler();
            await().atMost(WAIT).untilAsserted(() ->
                    assertThat(engine.getTrigger(first).getJobDataMap()).containsKey(ScheduleConstants.WAIT_SINCE));
            var plans = center.getBean(ReportPlanMapper.class);
            plans.updateById(ReportPlan.builder().planId(1L)
                    .runMode(ReportPlan.CRON).cronExpression(FUTURE_CRON).build(), true);
            plans.deleteByPrimaryKey(2L);
            plans.updateById(ReportPlan.builder().planId(3L).region("new").build(), true);
        }
        try (var worker = start(WORKER); var center = start(CENTER)) {
            var api = center.getBean(Easy4jScheduler.class);
            assertThat(api.getScheduler().getTrigger(first)).isInstanceOf(CronTrigger.class);
            assertThat(api.checkJobExists(JobKey.jobKey("2", ReportPlanLoader.GROUP))).isFalse();
            await().atMost(WAIT).untilAsserted(() -> {
                var rows = database.query(WhereBuild.get(), ReportOutput.class);
                assertThat(rows).extracting(ReportOutput::getRegion).containsExactly("new");
                var detail = center.getBean(JobHistory.class).detail(rows.get(0).getExecutionId());
                assertThat(detail).isNotNull();
                assertThat(detail.getStatus()).isEqualTo(JobExecutionDetail.SUCCESS);
            });
        }
    }

    /**
     * 构造未完成的一次性报表计划。
     *
     * @param id 稳定主键
     * @param region 分区
     * @param date 业务日期，可以传无效日期验证事务回滚
     * @return 尚未插入数据库的实体
     */
    private ReportPlan once(long id, String region, String date) {
        return ReportPlan.builder().planId(id).runMode(ReportPlan.ONCE)
                .region(region).businessDate(date).build();
    }
}
