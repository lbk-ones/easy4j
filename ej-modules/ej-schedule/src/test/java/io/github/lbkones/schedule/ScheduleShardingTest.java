package io.github.lbkones.schedule;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.common.utils.servletmvc.Easy4jServlet;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.dispatchfixture.DispatchFixtures;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.schedule.rpc.TaskRpc;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static io.github.lbkones.schedule.DispatchIntegrationTest.application;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 通过真实 Quartz、共享 H2 和回环 RPC 验证受管分片任务。
 * 每个用例使用独立应用和注册库，容器按相反顺序释放 Worker、中心及历史线程。
 */
class ScheduleShardingTest {
    private static final JobKey LOCAL = JobKey.jobKey("DispatchFixtures_partitionparts", "test");

    /**
     * 在无历史数据库的应用提交最大规模批次。首片阻塞时通过控制台停止，
     * 其余一千六百多万片不能预先建流水，停止后仍可按原总数直接补跑最后一片。
     *
     * @throws Exception 调度、读取进度、提交停止或等待 Worker 失败
     */
    @Test
    void stopsLargestBatchWithoutMaterializingTheTailAndReplaysLastIndex() throws Exception {
        var servlet = new Easy4jServlet("easy4j-console-ui");
        servlet.setObtainClasses(new Class<?>[]{ScheduleConsoleController.class});
        servlet.init(new MockServletConfig());
        int count = ScheduleConstants.MAX_SHARD_COUNT;
        try (var app = application("CENTER", null, Map.of("spring.quartz.job-store-type", "memory"));
             var scope = Easy4j.useApplicationContext(app)) {
            var api = app.getBean(Easy4jScheduler.class);
            var center = app.getBean(DispatchCenter.class);
            var local = app.getBean(DispatchFixtures.class);
            var key = new ScheduleConsoleController.Key("largest", "test");
            api.scheduleJob(new JobInfo()
                    .setJobGroup(key.group())
                    .setJobName(key.name())
                    .setCronTab("0 0 8 1 1 ? 2099")
                    .setHandler("order.partition")
                    .setShardCount(count));
            try {
                post(servlet, "trigger", Map.of("job", key, "parameters", Map.of("hold", true)), 200);
                var task = local.shards.poll(5, TimeUnit.SECONDS);
                assertThat(task).isNotNull();
                assertThat(task.getShardIndex()).isZero();
                var request = new MockHttpServletRequest("GET", "/api/schedule/shard-batches");
                var response = new MockHttpServletResponse();
                servlet.service(request, response);
                var row = JacksonUtil.getMapper().readTree(response.getContentAsString()).get(0);
                assertThat(row.get("batchId").asString()).isEqualTo(task.getBatchId());
                assertThat(row.get("inFlight").asInt()).isOne();
                assertThat(row.get("total").asInt()).isEqualTo(count);
                assertThat(row.get("status").asString()).isEqualTo("RUNNING");
                post(servlet, "shard-stop", Map.of("batchId", "unknown"), 409);
                post(servlet, "shard-stop", Map.of("batchId", task.getBatchId()), 200);
                assertThat(center.shardBatches().get(0).getStatus()).isEqualTo("STOPPING");
            } finally {
                local.release.countDown();
            }
            await().until(() -> center.shardBatches().get(0).getStatus().equals("STOPPED"));
            var stopped = center.shardBatches().get(0);
            assertThat(stopped.getSuccess()).isOne();
            assertThat(stopped.getSkipped()).isEqualTo(count - 1);
            assertThat(stopped.getInFlight()).isZero();
            post(servlet, "trigger", Map.of("job", key, "shardIndex", count - 1, "expectedShardCount", count), 200);
            var last = local.shards.poll(5, TimeUnit.SECONDS);
            assertThat(last).isNotNull();
            assertThat(last.getShardInfo().hexPrefix()).isEqualTo("ffffff");
            await().until(() -> center.shardBatches().get(0).getStatus().equals("SUCCESS"));
            assertThat(center.shardBatches().get(0).getTotal()).isOne();
            assertThat(local.shards).isEmpty();
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 无参处理器不能处理分片。以确定性故障复现大批次循环失败，
     * 验证中心在阈值处停止生成后续流水，失败明细不会被常规历史采样过滤。
     *
     * @throws Exception 注册任务、调度或查询进度失败
     */
    @Test
    void tripsAfterConsecutiveFailuresAndRetainsErrorHistory() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:circuit_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var app = application("CENTER", source, Map.of(
                "easy4j.schedule.shard-failure-threshold", "3",
                "easy4j.schedule.shard-history-sample", "100"))) {
            var center = app.getBean(DispatchCenter.class);
            var history = app.getBean(JobHistory.class);
            app.getBean(Easy4jScheduler.class).scheduleTempJob(new JobInfo()
                    .setJobGroup("local")
                    .setJobName("circuit")
                    .setHandler("order.fail")
                    .setShardCount(1_000_000));
            await().untilAsserted(() -> {
                assertThat(center.shardBatches()).hasSize(1);
                var result = center.shardBatches().get(0);
                assertThat(result.getStatus()).isEqualTo("FAILED");
                assertThat(result.getFailed()).isEqualTo(3);
                assertThat(result.getSkipped()).isEqualTo(999_997);
                assertThat(result.getLastError()).contains("连续 3 片");
                assertThat(history.page(null, null, null, "FAILED", null, null, 1, 10, result.getBatchId())
                        .getTotal()).isEqualTo(3);
            });
        }
    }

    /**
     * 两个单槽 Worker 执行五片。验证并行派发、容量复用、局部失败和在途定义快照，
     * 同一任务修改为普通任务后再运行时不应沿用旧批次或单次参数。
     *
     * @throws Exception 调度、等待收件或读取历史失败
     */
    @Test
    void distributesByCapacityAndKeepsTheBatchSnapshot() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:shards_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var settings = Map.<String, Object>of("easy4j.schedule.worker-threads", "1");
        try (var app = application("CENTER", source, Map.of());
             var first = application("WORKER", source, settings);
             var second = application("WORKER", source, settings)) {
            var api = app.getBean(Easy4jScheduler.class);
            var history = app.getBean(JobHistory.class);
            var left = first.getBean(DispatchFixtures.class);
            var right = second.getBean(DispatchFixtures.class);
            assertThat(app.getBean(DispatchCenter.class).workers()).hasSize(2);
            var job = JobKey.jobKey("daily", "partition");
            api.scheduleJob(new JobInfo()
                    .setJobGroup(job.getGroup())
                    .setJobName(job.getName())
                    .setCronTab("0 0 8 1 1 ? 2099")
                    .setHandler("order.partition")
                    .setAllowConcurrent(false)
                    .setShardCount(5)
                    .setDispatch(true)
                    .setWorkerOnly(true));
            assertThat(api.getAllJobs()).filteredOn(item -> job.getName().equals(item.getJobName()))
                    .singleElement().satisfies(item -> assertThat(item.isAllowConcurrent()).isFalse());
            var data = new JobDataMap();
            data.put("hold", true);
            data.put("fail", true);
            data.put(ScheduleConstants.SHARD_COUNT, 1);
            try {
                api.startJob(job, data);
                await().until(() -> left.shards.size() == 1 && right.shards.size() == 1);
                assertThat(api.updateShardCount(job, 1, 5)).isTrue();
                /*
                 * 第一片一直占用一个节点。第二片失败释放的节点仍应完成剩余三片，
                 * 用以验证批次按实际完成顺序补位，不等待最早派发的慢分片。
                 */
                var free = left.shards.element().getShardIndex() == 1 ? left : right;
                free.release.countDown();
                await().until(() -> free.shards.size() == 4);
            } finally {
                left.release.countDown();
                right.release.countDown();
            }
            String batch = left.shards.element().getBatchId();
            assertThat(batch).isNotBlank();
            await().untilAsserted(() -> {
                var rows = history.page(null, null, null, null, null, null, 1, 10, batch).getRecords();
                assertThat(rows).extracting(JobExecutionDetail::getShardIndex).containsExactly(0, 1, 2, 3, 4);
                assertThat(rows).extracting(JobExecutionDetail::getStatus)
                        .containsExactly("SUCCESS", "FAILED", "SUCCESS", "SUCCESS", "SUCCESS");
                assertThat(rows).extracting(JobExecutionDetail::getExecutionId).doesNotHaveDuplicates();
            });
            var results = new ArrayList<>(left.shards);
            results.addAll(right.shards);
            assertThat(results).extracting(TaskContext::getShardIndex).containsExactlyInAnyOrder(0, 1, 2, 3, 4);
            for (var result : results) {
                assertThat(result.getShardCount()).isEqualTo(5);
                assertThat(result.getBatchId()).isEqualTo(batch);
                assertThat(result.getParameters()).containsOnlyKeys("hold", "fail");
                assertThat(history.detail(result.getExecutionId()).getExecutionLog())
                        .contains("处理分片 " + result.getShardIndex());
            }
            assertThat(app.getBean(DispatchFixtures.class).shards).isEmpty();
            left.shards.clear();
            right.shards.clear();
            api.startJobNow(job);
            await().until(() -> left.shards.size() + right.shards.size() == 1);
            TaskContext single = left.shards.isEmpty() ? right.shards.element() : left.shards.element();
            assertThat(single.getShardInfo()).isEqualTo(ShardInfo.SINGLE);
            assertThat(single.getParameters()).isEmpty();
        }
    }

    /**
     * 关闭远程分发时，动态处理器也按同一规则划分参数。无参方法无法区分数据范围，
     * 必须在调用业务前失败，不能把会抛出业务异常的原方法重复执行。
     *
     * @throws Exception 动态注册、调度或等待历史失败
     */
    @Test
    void handlesLocalDynamicJobsAndRejectsHandlersWithoutContext() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:handler_shards_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var app = application("CENTER", source, Map.of())) {
            var api = app.getBean(Easy4jScheduler.class);
            var history = app.getBean(JobHistory.class);
            var local = app.getBean(DispatchFixtures.class).shards;
            var job = new JobInfo()
                    .setJobGroup("local")
                    .setJobName("dynamic")
                    .setShardCount(2)
                    .setHandler("order.partition");
            api.scheduleTempJob(job);
            await().until(() -> local.size() == 2);
            assertThat(local).extracting(TaskContext::getShardIndex).containsExactly(0, 1);
            assertThat(local).extracting(TaskContext::getBatchId)
                    .doesNotContainNull().containsOnly(local.element().getBatchId());
            api.scheduleTempJob(job.setJobName("invalid").setHandler("order.fail"));
            await().untilAsserted(() -> {
                var rows = history.page("local.invalid", null, null, "FAILED", null, null, 1, 10).getRecords();
                assertThat(rows).hasSize(2);
                assertThat(history.detail(rows.get(0).getExecutionId()).getExecutionLog()).contains("TaskContext");
            });
        }
    }

    /**
     * 模拟旧节点明确拒绝后由新节点接管，在回传缺失时等待原流水超时，不再重投业务。
     * 最大逻辑分片数下限制中心只有一个等待额度，连续故障保护须阻止遍历整个尾部。
     *
     * @throws Exception 配置中心、模拟注册节点或等待回传失败
     */
    @Test
    void rediscoversAfterRejectionAndStopsOnMissingCallback() throws Exception {
        var registry = mock(Registry.class);
        var rpc = mock(TaskRpc.class);
        var services = Set.of("inventory");
        var metadata = Map.of(ScheduleConstants.META_SESSION, "session",
                ScheduleConstants.META_SHARDING, "true", ScheduleConstants.META_CAPACITY, "64");
        var original = new RegistryNode("old", "127.0.0.1", 9011, services, metadata);
        var replacement = new RegistryNode("new", "127.0.0.1", 9012, services, metadata);
        var online = new AtomicReference<>(original);
        when(registry.discover("inventory")).thenAnswer(call -> List.of(online.get()));
        var endpoint = new AtomicReference<TaskRpc.Endpoint>();
        when(rpc.bind(any())).thenAnswer(call -> {
            endpoint.set(call.getArgument(0));
            return new Host("127.0.0.1", 9010);
        });
        List<JobExecutionDetail> attempts = new ArrayList<>();
        var metrics = new SimpleMeterRegistry();
        when(rpc.dispatch(any(), any())).thenAnswer(call -> {
            RegistryNode target = call.getArgument(0);
            JobExecutionDetail event = call.getArgument(1);
            attempts.add(event.toBuilder().build());
            if (target == original) {
                online.set(replacement);
                return false;
            }
            if (event.getShardIndex() == 0) {
                var result = event.toBuilder()
                        .status(JobExecutionDetail.SUCCESS)
                        .finishedAt(event.getStartedAt() + 1)
                        .build();
                assertThat(endpoint.get().accept("session", result)).isTrue();
                assertThat(endpoint.get().accept("session", result)).isFalse();
            } else {
                /*
                 * 下一片刚派发时检查实时指标，不能等长批次结束才累计，也不能把重复回传记两次。
                 */
                assertThat(metrics.get("easy4j.schedule.shard.success").counter().count()).isEqualTo(1);
                assertThat(metrics.get("easy4j.schedule.shard.retry").counter().count()).isEqualTo(1);
            }
            return true;
        });
        var detail = JobBuilder.newJob(NonConcurrentJob.class)
                .withIdentity("large", "batch")
                .usingJobData(ScheduleConstants.DISPATCH, true)
                .usingJobData(ScheduleConstants.HANDLER, "inventory")
                .usingJobData(ScheduleConstants.SHARD_COUNT, ScheduleConstants.MAX_SHARD_COUNT)
                .build();
        var context = mock(JobExecutionContext.class);
        when(context.getJobDetail()).thenReturn(detail);
        when(context.getMergedJobDataMap()).thenReturn(detail.getJobDataMap());
        when(context.getTrigger()).thenReturn(TriggerBuilder.newTrigger().build());
        var options = new ScheduleProperties();
        options.setMaxPending(1);
        options.setTimeoutMillis(500);
        options.setShardRetryDelayMillis(1);
        options.setShardFailureThreshold(1);
        Metrics.addRegistry(metrics);
        try (var center = new DispatchCenter(options, null, mock(JobHistory.class), rpc, registry, null)) {
            assertThatThrownBy(() -> center.execute(context, null)).isInstanceOf(JobExecutionException.class);
            assertThat(attempts).extracting(JobExecutionDetail::getWorkerId).containsExactly("old", "new", "new");
            assertThat(attempts).extracting(JobExecutionDetail::getShardIndex).containsExactly(0, 0, 1);
            assertThat(attempts.get(0).getExecutionId()).isEqualTo(attempts.get(1).getExecutionId());
            var result = center.shardBatches().get(0);
            assertThat(result.getParallelism()).isOne();
            assertThat(result.getSuccess()).isOne();
            assertThat(result.getRetries()).isOne();
            assertThat(result.getTimeout()).isOne();
            assertThat(result.getInFlight()).isZero();
            assertThat(result.getSkipped()).isEqualTo(ScheduleConstants.MAX_SHARD_COUNT - 2);
            assertThat(metrics.get("easy4j.schedule.shard.success").counter().count()).isEqualTo(1);
            assertThat(metrics.get("easy4j.schedule.shard.error").counter().count()).isEqualTo(1);
            assertThat(metrics.get("easy4j.schedule.shard.skipped").counter().count()).isEqualTo(result.getSkipped());
        } finally {
            Metrics.removeRegistry(metrics);
            metrics.close();
        }
    }

    /**
     * 复现仅限 Worker 的一次性批次中同时出现成功、拒绝和受理应答丢失的情况。
     * 旧版本节点不得接收分片，中心不能因部分拒绝而重排整个一次性触发器。
     *
     * @throws Exception 配置 Quartz 上下文或模拟节点通信失败
     */
    @Test
    void neverReschedulesPartiallyAcceptedOnceOrRoutesToLegacyWorkers() throws Exception {
        var registry = mock(Registry.class);
        var rpc = mock(TaskRpc.class);
        var services = Set.of("orders");
        var legacy = new RegistryNode("legacy", "127.0.0.1", 9001, services, Map.of());
        var worker = new RegistryNode("worker", "127.0.0.1", 9002, services,
                Map.of(ScheduleConstants.META_SESSION, "session", ScheduleConstants.META_SHARDING, "true"));
        when(registry.discover("orders")).thenReturn(List.of(legacy, worker));
        var endpoint = new AtomicReference<TaskRpc.Endpoint>();
        when(rpc.bind(any())).thenAnswer(call -> {
            endpoint.set(call.getArgument(0));
            return new Host("127.0.0.1", 9000);
        });
        List<Integer> sent = new ArrayList<>();
        when(rpc.dispatch(any(), any())).thenAnswer(call -> {
            assertThat((RegistryNode) call.getArgument(0)).isSameAs(worker);
            JobExecutionDetail shard = call.getArgument(1);
            sent.add(shard.getShardIndex());
            if (shard.getShardIndex() == 1) {
                return false;
            }
            /*
             * 模拟远程业务已经结束、回调先到，但第三片的受理响应在传输中丢失。
             */
            var result = shard.toBuilder()
                    .status(JobExecutionDetail.SUCCESS)
                    .finishedAt(shard.getStartedAt() + 1)
                    .build();
            assertThat(endpoint.get().accept("session", result)).isTrue();
            if (shard.getShardIndex() == 2) {
                throw new IllegalStateException("模拟受理应答丢失");
            }
            return true;
        });
        var detail = JobBuilder.newJob(RoutingJob.class)
                .withIdentity("once", "batch")
                .usingJobData(ScheduleConstants.DISPATCH, true)
                .usingJobData(ScheduleConstants.WORKER_ONLY, true)
                .usingJobData(ScheduleConstants.HANDLER, "orders")
                .usingJobData(ScheduleConstants.SHARD_COUNT, 3)
                .build();
        var context = mock(JobExecutionContext.class);
        when(context.getJobDetail()).thenReturn(detail);
        when(context.getMergedJobDataMap()).thenReturn(detail.getJobDataMap());
        when(context.getTrigger()).thenReturn(TriggerBuilder.newTrigger().withIdentity("once", "batch").build());
        var options = new ScheduleProperties();
        options.setShardRetryLimit(1);
        options.setShardRetryDelayMillis(1);
        try (var center = new DispatchCenter(options, null, mock(JobHistory.class), rpc, registry, null)) {
            assertThatThrownBy(() -> center.execute(context, null))
                    .isInstanceOf(JobExecutionException.class)
                    .hasMessageContaining("分片未全部成功");
            assertThat(sent).containsExactly(0, 1, 1, 2);
            var result = center.shardBatches().get(0);
            assertThat(result.getSuccess()).isEqualTo(2);
            assertThat(result.getRejected()).isOne();
            assertThat(result.getRetries()).isOne();
            verify(context, never()).getScheduler();
        }
    }

    /**
     * 通过控制台路由修改分片及单片补跑。一次触发内只有失败片请求重试，
     * 其余片依然各执行一次。校验过期表单、非法编号、保留键和等待期间定义变更。
     *
     * @throws Exception Servlet 绑定、Quartz 调用或读取历史失败
     */
    @Test
    void managesShardsAndReplaysOnlyTheRequestedIndex() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:local_shards_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var servlet = new Easy4jServlet("easy4j-console-ui");
        servlet.setObtainClasses(new Class<?>[]{ScheduleConsoleController.class});
        servlet.init(new MockServletConfig());
        try (var app = application("CENTER", source, Map.of());
             var scope = Easy4j.useApplicationContext(app)) {
            var history = app.getBean(JobHistory.class);
            var scheduler = app.getBean(Scheduler.class);
            var local = app.getBean(DispatchFixtures.class).localShards;
            var job = new ScheduleConsoleController.Key(LOCAL.getName(), LOCAL.getGroup());
            var controller = new ScheduleConsoleController();
            var definition = controller.dashboard().jobs().stream()
                    .filter(row -> row.key().equals(job)).findFirst().orElseThrow();
            assertThat(definition.shardCount()).isEqualTo(3);
            assertThat(definition.shardEditable()).isTrue();
            post(servlet, "trigger", Map.of("job", job, "parameters", Map.of("fail", true)), 200);
            await().until(() -> local.size() >= 3);
            var first = local.element();
            assertThat(first.batchId()).isNotBlank();
            assertThat(local).extracting(ShardInfo::shardIndex).containsExactly(0, 1, 2);
            assertThat(local).filteredOn(shard -> shard.matches(-1L)).extracting(ShardInfo::shardIndex)
                    .containsExactly(2);
            await().untilAsserted(() -> assertThat(history.page(LOCAL.toString(), null, null,
                    null, null, null, 1, 10, first.batchId()).getRecords())
                    .extracting(JobExecutionDetail::getStatus).containsExactly("SUCCESS", "FAILED", "SUCCESS"));
            local.clear();
            var change = Map.of("job", job, "expectedShardCount", 3, "shardCount", 4);
            post(servlet, "shards", change, 200);
            post(servlet, "shards", change, 409);
            post(servlet, "shards", Map.of("job", job, "expectedShardCount", 4, "shardCount", 2.5), 400);
            post(servlet, "shards", Map.of("job", job, "expectedShardCount", 4,
                    "shardCount", ScheduleConstants.MAX_SHARD_COUNT + 1), 400);
            post(servlet, "trigger", Map.of("job", job, "shardIndex", 0, "expectedShardCount", 3), 409);
            post(servlet, "trigger", Map.of("job", job, "shardIndex", 4, "expectedShardCount", 4), 400);
            post(servlet, "trigger", Map.of("job", job, "parameters", Map.of(ScheduleConstants.SHARD_INDEX, 1)), 400);
            var replay = Map.of("job", job, "shardIndex", 0, "expectedShardCount", 4);
            post(servlet, "trigger", replay, 200);
            var only = local.poll(5, TimeUnit.SECONDS);
            assertThat(only).isNotNull();
            assertThat(only.shardIndex()).isZero();
            assertThat(only.shardCount()).isEqualTo(4);
            assertThat(only.batchId()).isNotEqualTo(first.batchId());
            await().until(() -> history.stats(null, null).getTotal() == 4);
            var list = new MockHttpServletRequest("GET", "/api/schedule/history");
            list.setParameter("batchId", only.batchId());
            var response = new MockHttpServletResponse();
            servlet.service(list, response);
            assertThat(response.getStatus()).isEqualTo(200);
            var page = JacksonUtil.getMapper().readTree(response.getContentAsString()).get("page");
            assertThat(page.get("total").asInt()).isOne();
            assertThat(page.get("records").get(0).get("shardIndex").asInt()).isZero();

            /*
             * 将已提交的补跑留在队列里，变更定义后再启动调度器。
             * 如果直接按新配置执行，编号 0 会被错误扩大成未分片的整批业务。
             */
            scheduler.standby();
            post(servlet, "trigger", replay, 200);
            post(servlet, "shards", Map.of("job", job, "expectedShardCount", 4, "shardCount", 1), 200);
            scheduler.start();
            await().until(() -> history.stats(null, null).getRejected() == 1);
            assertThat(local).isEmpty();
            scheduler.triggerJob(LOCAL);
            assertThat(local.poll(5, TimeUnit.SECONDS)).isEqualTo(ShardInfo.SINGLE);
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 复用管理端实际的 JSON 解析及状态码映射，错误时显示响应正文。
     *
     * @param servlet 已初始化的调度控制台 Servlet
     * @param operation 接口相对路径
     * @param body 本次操作的请求参数
     * @param expected 预期 HTTP 状态码
     * @throws Exception 序列化或接口调用失败
     */
    private static void post(Easy4jServlet servlet, String operation, Object body, int expected) throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/schedule/" + operation);
        request.setContentType("application/json");
        request.setContent(JacksonUtil.getMapper().writeValueAsBytes(body));
        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(expected);
    }
}
