package io.github.lbkones.schedule.history;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.time.SystemClock;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static io.github.lbkones.schedule.history.JobExecutionDetail.FAILED;
import static io.github.lbkones.schedule.history.JobExecutionDetail.REJECTED;
import static io.github.lbkones.schedule.history.JobExecutionDetail.RUNNING;
import static io.github.lbkones.schedule.history.JobExecutionDetail.SUCCESS;
import static io.github.lbkones.schedule.history.JobExecutionDetail.TIMEOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 验证分片历史的采样边界和 Worker 满载时的回传行为。
 * 中心使用独立的 H2 内存库，Worker 使用可阻塞的回调模拟慢连接，每个测试独立释放后台线程。
 */
class ShardHistoryTest {

    /**
     * 构造同批次中未选入常规历史的分片事件。同一编号的开始和结束事件共享流水号。
     *
     * @param index 从零开始的分片编号，取值为 0 到 7
     * @param status 事件状态，运行中的事件不携带结束时间
     * @return 独立可修改的分片快照
     */
    private static JobExecutionDetail shard(int index, String status) {
        return JobExecutionDetail.builder()
                .executionId("part-" + index)
                .jobId("reports.daily")
                .batchId("batch")
                .shardCount(8)
                .shardIndex(index)
                .sampledOut(true)
                .startedAt(100)
                .finishedAt(RUNNING.equals(status) ? null : 101L)
                .status(status)
                .build();
    }

    /**
     * 未采样分片的开始和成功事件不落库。缺失开始行时，三种异常终态都要能独立补建完整明细。
     */
    @Test
    void storesExceptionalOutcomesEvenWhenRegularHistoryIsSampledOut() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:shard_history_" + SystemClock.nanoTime() + ";DB_CLOSE_DELAY=-1");
        try (JobHistory center = new JobHistory(source, true, 0, 16, 0)) {
            center.submit(shard(0, RUNNING));
            center.submit(shard(1, SUCCESS));
            center.submit(shard(2, FAILED));
            center.submit(shard(3, REJECTED));
            center.submit(shard(4, TIMEOUT));
            /*
             * 中心单线程按提交顺序写库。最后放入已选中的成功事件，等其提交后再检查未采样的行，
             * 避免消费者尚未开始时就把查不到明细误判为采样成功。
             */
            center.submit(shard(5, SUCCESS).toBuilder().sampledOut(false).build());
            await().untilAsserted(() -> assertNotNull(center.detail("part-5")));
            assertNull(center.detail("part-0"));
            assertNull(center.detail("part-1"));
            var page = center.page(null, null, null, null, null, null, 1, 10, "batch");
            assertThat(page.getRecords()).extracting(JobExecutionDetail::getShardIndex)
                    .containsExactly(2, 3, 4, 5);
            assertThat(page.getRecords()).extracting(JobExecutionDetail::getStatus)
                    .containsExactly(FAILED, REJECTED, TIMEOUT, SUCCESS);
        }
    }

    /**
     * 即使收到未采样标记，Worker 在有余量时也必须回传所有有效事件，由中心判断是否写库。
     * 多个消费者可能乱序完成，关闭排空队列后核对各状态各出现一次。
     */
    @Test
    void workerReportsEveryStatusRegardlessOfSampling() {
        var reports = new LinkedBlockingQueue<JobExecutionDetail>();
        try (JobHistory worker = new JobHistory(reports::add, 8)) {
            worker.submit(shard(0, RUNNING));
            worker.submit(shard(0, SUCCESS));
            worker.submit(shard(1, FAILED));
            worker.submit(shard(2, REJECTED));
            worker.submit(shard(3, TIMEOUT));
        }
        assertThat(reports).extracting(JobExecutionDetail::getStatus)
                .containsExactlyInAnyOrder(RUNNING, SUCCESS, FAILED, REJECTED, TIMEOUT);
    }

    /**
     * 让四个回传线程都停在模拟 RPC 中，再占满唯一的排队位置。普通流水及分片开始事件应立即返回，
     * 分片成功和失败则要在提交线程同步回传，以便中心释放相应的并发名额。
     *
     * @throws Exception 消费者启动或生产者返回超时，或等待期间被中断
     */
    @Test
    void fullQueueReportsOnlyShardOutcomesOnTheSubmittingThread() throws Exception {
        var occupied = new LinkedBlockingQueue<Integer>();
        var release = new CountDownLatch(1);
        var reports = new LinkedBlockingQueue<JobExecutionDetail>();
        var senders = new LinkedBlockingQueue<Thread>();
        try (JobHistory worker = new JobHistory(detail -> {
            Integer index = detail.getShardIndex();
            if (index != null && index < 4) {
                occupied.add(index);
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return;
            }
            senders.add(Thread.currentThread());
            reports.add(detail);
        }, 1)) {
            var producer = Easy4jThreads.newSingleThreadExecutor("shard-history-producer-", true);
            try {
                /*
                 * 每次等消费者取走一条再提交下一条，保证首四条都已离开容量为一的队列。
                 */
                for (int index = 0; index < 4; index++) {
                    worker.submit(shard(index, RUNNING));
                    assertEquals(index, occupied.poll(5, TimeUnit.SECONDS));
                }
                worker.submit(shard(4, RUNNING));
                var submission = producer.submit(() -> {
                    worker.submit(JobExecutionDetail.builder()
                            .executionId("ordinary")
                            .jobId("reports.standard")
                            .startedAt(100)
                            .finishedAt(101L)
                            .status(SUCCESS)
                            .build());
                    worker.submit(shard(5, RUNNING));
                    var success = shard(6, SUCCESS);
                    worker.submit(success);
                    success.setStatus(FAILED);
                    worker.submit(shard(7, FAILED));
                    return Thread.currentThread();
                });
                /*
                 * 释放消费者之前必须收到两条独立的终态快照。若提交等待可用队列空间，这里会超时。
                 */
                Thread sender = submission.get(5, TimeUnit.SECONDS);
                assertSame(sender, senders.poll());
                assertSame(sender, senders.poll());
                assertThat(reports).extracting(JobExecutionDetail::getStatus).containsExactly(SUCCESS, FAILED);
            } finally {
                release.countDown();
                producer.shutdownNow();
            }
        }
        assertThat(reports).extracting(JobExecutionDetail::getExecutionId)
                .containsExactly("part-6", "part-7", "part-4");
    }
}
