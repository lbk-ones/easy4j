package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.schedule.Config;
import io.github.lbkones.schedule.Easy4jScheduler;
import io.github.lbkones.schedule.EnableEasy4jSchedule;
import io.github.lbkones.schedule.ScheduleConsoleController;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.dispatch.ShardBatchStatus;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.schedule.history.JobHistory;
import okhttp3.Interceptor;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.CronTrigger;
import org.quartz.JobKey;
import org.quartz.TriggerKey;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.quartz.autoconfigure.QuartzAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

/**
 * 两个独立的 Spring Boot 容器通过回环 TCP 分发和回传，共用一次测试独占的 H2 库。
 * 控制台请求经过真实 Servlet 和 Quartz。仅把 S3 服务替换为传输层的本地响应，
 * 不读取开发机凭据。用例结束时依次关闭中心、Worker、SDK 和 Servlet。
 */
class S3ScanIntegrationTest {
    private static final String WORKER = "WORKER";
    private static final String SCAN_ID = "inventory-001";
    private static final String LAST_PREFIX = """
            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
              <Name>inventory</Name><KeyCount>1</KeyCount><IsTruncated>false</IsTruncated>
              <Contents><Key>data/ffff/report</Key><LastModified>2026-01-01T00:00:00.000Z</LastModified><Size>8192</Size></Contents>
            </ListBucketResult>
            """;
    private final JdbcDataSource source = new JdbcDataSource();
    private final Easy4jServlet servlet = new Easy4jServlet("easy4j-console-ui");

    /**
     * 中心只使用动态定义，将扫描范围限定在独立包，防止本机意外注册 Worker 处理器。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableEasy4jSchedule(basePackages = "io.github.lbkones.schedule.example.s3scan.center")
    @Import({QuartzAutoConfiguration.class, Config.class})
    static class CenterApplication {
    }

    /**
     * 正常扫描处理器，让框架完成构造器注入与节点注册。客户端保留真实的签名和解析逻辑。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableEasy4jSchedule(basePackages = "io.github.lbkones.schedule.example.s3scan")
    @Import({QuartzAutoConfiguration.class, Config.class})
    static class WorkerApplication {
        /**
         * 使用离线凭据与本地响应创建客户端，容器销毁时自动调用 close。
         *
         * @param service 仅当前用例可见的 S3 请求拦截器
         * @return 本 Worker 独占的客户端
         */
        @Bean
        S3Pages inventoryPages(Interceptor service) {
            return S3ScanExampleTest.pages(service);
        }
    }

    /**
     * 每个用例独占一个内存库和调度控制台入口，隔离注册表、执行记录和业务进度。
     *
     * @throws Exception 控制台 Servlet 无法初始化
     */
    @BeforeEach
    void prepare() throws Exception {
        source.setURL("jdbc:h2:mem:inventory_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        servlet.setObtainClasses(new Class<?>[]{ScheduleConsoleController.class});
        servlet.init(new MockServletConfig());
    }

    /**
     * 两个应用容器退出后销毁独立控制台，断言失败时也释放 Servlet 资源。
     */
    @AfterEach
    void closeConsole() {
        servlet.destroy();
    }

    /**
     * 使用系统分配的本机端口、独立调度器名称及共享 JDBC 注册表，避免依赖外部服务。
     *
     * @param role 节点角色，取 CENTER 或 WORKER
     * @param service Worker 使用的离线 S3 响应脚本，中心传 null
     * @return 已启动的应用容器，调用方负责关闭
     */
    private ConfigurableApplicationContext start(String role, Interceptor service) {
        boolean worker = WORKER.equals(role);
        return new SpringApplicationBuilder(worker ? WorkerApplication.class : CenterApplication.class)
                .web(WebApplicationType.NONE)
                .registerShutdownHook(false)
                .initializers(context -> {
                    var beans = context.getBeanFactory();
                    beans.registerSingleton("dataSource", source);
                    if (worker) {
                        beans.registerSingleton("inventoryService", service);
                    }
                })
                .run("--spring.quartz.job-store-type=memory",
                        "--spring.datasource.url=" + source.getURL(),
                        "--spring.quartz.scheduler-name=inventory-" + role + UUID.randomUUID(),
                        "--spring.quartz.properties.org.quartz.threadPool.threadCount=2",
                        "--spring.quartz.auto-startup=false",
                        "--easy4j.schedule.role=" + role,
                        "--easy4j.schedule.node-id=" + role,
                        "--easy4j.schedule.host=127.0.0.1",
                        "--easy4j.schedule.port=0",
                        "--easy4j.schedule.worker-threads=2",
                        "--easy4j.schedule.heartbeat-millis=300",
                        "--easy4j.schedule.timeout-millis=15000",
                        "--easy4j.schedule.shard-history-sample=100",
                        "--easy4j.rpc.server.bind-address=127.0.0.1");
    }

    /**
     * 经控制台提交手动触发。响应仅确认受理，调用方须等待实际分片回传后再核对业务结果。
     *
     * @param input 包含任务键的请求体，单片补跑时另带编号和原分片总数
     * @throws Exception 请求序列化或 Servlet 处理失败
     */
    private void trigger(Map<String, ?> input) throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/schedule/trigger");
        request.setContentType("application/json");
        request.setContent(JacksonUtil.getMapper().writeValueAsBytes(input));
        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
    }

    /**
     * 通过控制台连续补跑两次末片。两次应有独立的执行流水和批次号，
     * 但 Worker 只请求一次末片前缀，业务库只保留一行已完成的对象统计。
     *
     * @throws Exception 应用启动、控制台请求、注册任务或读取业务进度失败
     */
    @Test
    void replaysLastShardThroughConsoleWithoutDoubleCounting() throws Exception {
        S3ScanHandler.initializeSchema(source);
        var database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        var prefixes = new ConcurrentLinkedQueue<String>();
        Interceptor service = chain -> {
            var request = chain.request();
            prefixes.add(request.url().queryParameter("prefix"));
            return S3ScanExampleTest.response(request, 200, LAST_PREFIX);
        };
        try (var worker = start(WORKER, service);
             var center = start(ScheduleConstants.CENTER_ROLE, null);
             var scope = Easy4j.useApplicationContext(center)) {
            assertThat(worker.getBeansOfType(S3ScanHandler.class)).hasSize(1);
            assertThat(center.getBeansOfType(S3ScanHandler.class)).isEmpty();
            assertThat(center.getBeansOfType(S3Pages.class)).isEmpty();
            var scheduler = center.getBean(Easy4jScheduler.class);
            var history = center.getBean(JobHistory.class);
            /*
             * 周期触发器放到远期，避免用例自动提交全量盘点。两次手动补跑沿用定义里的业务编号，
             * 并核实非并发限制作用于整个任务键，时区与部署示例一致。
             */
            scheduler.scheduleJob(S3ScanHandler.job(SCAN_ID, "0 0 2 1 1 ? 2099"));
            var key = JobKey.jobKey("s3", "inventory");
            var detail = scheduler.getScheduler().getJobDetail(key);
            assertThat(detail.isConcurrentExecutionDisallowed()).isTrue();
            var trigger = (CronTrigger) scheduler.getScheduler().getTrigger(TriggerKey.triggerKey("s3", "inventory"));
            assertThat(trigger.getTimeZone().getID()).isEqualTo("Asia/Shanghai");

            var replay = Map.of("job", new ScheduleConsoleController.Key(key.getName(), key.getGroup()),
                    "shardIndex", 65_535, "expectedShardCount", 65_536);
            for (int run = 1; run <= 2; run++) {
                trigger(replay);
                int expected = run;
                await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                    var rows = history.page(key.toString(), null, null, null, null, null, 1, 10).getRecords();
                    assertThat(rows).hasSize(expected);
                    assertThat(rows).extracting(JobExecutionDetail::getBatchId).doesNotHaveDuplicates();
                    for (var row : rows) {
                        assertThat(row.getBatchId()).isNotBlank();
                        assertThat(row.getWorkerId()).isEqualTo(WORKER);
                        assertThat(row.getShardIndex()).isEqualTo(65_535);
                        assertThat(row.getShardCount()).isEqualTo(65_536);
                        assertThat(row.getStatus()).isEqualTo(JobExecutionDetail.SUCCESS);
                        assertThat(history.detail(row.getExecutionId()).getExecutionLog()).contains(SCAN_ID, "ffff");
                    }
                });
            }
            assertThat(prefixes).containsExactly("data/ffff/");
            var progress = database.query(WhereBuild.get(), ScanProgress.class);
            assertThat(progress).singleElement().satisfies(row -> {
                assertThat(row.getScanId()).isEqualTo(SCAN_ID);
                assertThat(row.getShardIndex()).isEqualTo(65_535);
                assertThat(row.isCompleted()).isTrue();
                assertThat(row.getPageCount()).isOne();
                assertThat(row.getObjectCount()).isOne();
                assertThat(row.getByteCount()).isEqualByComparingTo("8192");
            });
        }
    }

    /**
     * 中心按两个真实对象键切出三个左开右闭区间，控制台两次触发完整计划。
     * 首轮校验边界归属和越界截断，次轮仍应收到三片成功回传，但不能再次访问对象存储。
     *
     * @throws Exception 建表、创建计划、启动应用、触发任务或读取进度失败
     */
    @Test
    void scansMixedKeysThroughConsoleAndSkipsCompletedRanges() throws Exception {
        S3RangePlan.initializeSchema(source);
        var plan = new S3RangePlan(source, "https://127.0.0.1", "us-east-1", "inventory");
        plan.create("mixed", 3, List.of("a", "m"));
        var database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        /*
         * 只使用按字节序升序排列的 ASCII 键。服务端只按请求下界排除已扫描对象，
         * 整页返回余下所有键，由 Worker 自己截断上界。各键大小取不同的二次幂，
         * 分片字节和可以区分计数相同、实际边界归属却不同的结果。
         */
        var keys = List.of("1", "a", "a/child", "b", "m", "z/last");
        var starts = new CopyOnWriteArrayList<String>();
        Interceptor service = chain -> {
            var request = chain.request();
            String lower = request.url().queryParameter("start-after");
            starts.add(lower);
            var contents = new StringBuilder();
            int count = 0;
            for (int i = 0; i < keys.size(); i++) {
                String key = keys.get(i);
                if (lower != null && key.compareTo(lower) <= 0) {
                    continue;
                }
                count++;
                contents.append("""
                        <Contents><Key>%s</Key><LastModified>2026-01-01T00:00:00.000Z</LastModified>
                        <Size>%d</Size></Contents>
                        """.formatted(key, 1L << i));
            }
            String xml = """
                    <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
                      <Name>inventory</Name><KeyCount>%d</KeyCount><IsTruncated>false</IsTruncated>
                      %s
                    </ListBucketResult>
                    """.formatted(count, contents);
            return S3ScanExampleTest.response(request, 200, xml);
        };
        try (var worker = start(WORKER, service);
             var center = start(ScheduleConstants.CENTER_ROLE, null);
             var scope = Easy4j.useApplicationContext(center)) {
            assertThat(worker.getBeansOfType(S3RangeScanHandler.class)).hasSize(1);
            assertThat(center.getBeansOfType(S3RangeScanHandler.class)).isEmpty();
            var scheduler = center.getBean(Easy4jScheduler.class);
            var dispatch = center.getBean(DispatchCenter.class);
            scheduler.scheduleJob(plan.job("mixed", "0 0 2 1 1 ? 2099"));
            var key = JobKey.jobKey("s3-range", "inventory");
            var input = Map.of("job", new ScheduleConsoleController.Key(key.getName(), key.getGroup()));
            for (int run = 1; run <= 2; run++) {
                trigger(input);
                int expected = run;
                /*
                 * 成功明细开启了采样，用中心实际收尾的批次判断是否已收到本轮全部回传。
                 * 仅看业务进度无法区分第二轮正常跳过和第二轮根本没有执行。
                 */
                await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                    var batches = dispatch.shardBatches();
                    assertThat(batches).hasSize(expected);
                    assertThat(batches).extracting(ShardBatchStatus::getBatchId).doesNotHaveDuplicates();
                    assertThat(batches).allSatisfy(batch -> {
                        assertThat(batch.getJobId()).isEqualTo(key.toString());
                        assertThat(batch.isRemote()).isTrue();
                        assertThat(batch.getStatus()).isEqualTo(JobExecutionDetail.SUCCESS);
                        assertThat(batch.getTotal()).isEqualTo(3);
                        assertThat(batch.getSuccess()).isEqualTo(3);
                    });
                });
                assertThat(starts).containsExactlyInAnyOrder(null, "a", "m");
                var rows = database.query(WhereBuild.get(), RangeProgress.class);
                assertThat(rows).allSatisfy(row -> {
                    assertThat(row.getScanId()).isEqualTo("mixed");
                    assertThat(row.getShardCount()).isEqualTo(3);
                    assertThat(row.isCompleted()).isTrue();
                    assertThat(row.getPageCount()).isOne();
                });
                assertThat(rows).extracting(
                                RangeProgress::getShardIndex,
                                row -> S3KeyOrder.decode(row.getLowerHex()),
                                row -> S3KeyOrder.decode(row.getUpperHex()),
                                RangeProgress::getObjectCount,
                                row -> row.getByteCount().longValueExact())
                        .containsExactlyInAnyOrder(
                                tuple(0, null, "a", 2L, 3L),
                                tuple(1, "a", "m", 3L, 28L),
                                tuple(2, "m", null, 1L, 32L));
                assertThat(rows.stream().mapToLong(RangeProgress::getObjectCount).sum()).isEqualTo(keys.size());
                assertThat(rows.stream().mapToLong(row -> row.getByteCount().longValueExact()).sum()).isEqualTo(63L);
            }
        }
    }
}
