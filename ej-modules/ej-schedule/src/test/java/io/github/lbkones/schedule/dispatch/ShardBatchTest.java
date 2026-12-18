package io.github.lbkones.schedule.dispatch;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import org.junit.jupiter.api.Test;

import static io.github.lbkones.schedule.history.JobExecutionDetail.FAILED;
import static io.github.lbkones.schedule.history.JobExecutionDetail.REJECTED;
import static io.github.lbkones.schedule.history.JobExecutionDetail.SUCCESS;
import static io.github.lbkones.schedule.history.JobExecutionDetail.TIMEOUT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 直接驱动中心使用的分片游标，验证完整大批次、单片补跑与连续失败保护。
 * 测试线程负责领取和结算，不启动 Quartz、数据库或网络服务，也不保留已完成的分片集合。
 */
class ShardBatchTest {

    /**
     * 在一百万片全部完成后对比实际采样量和批次统计。
     * 选择不能整除总片数的采样间隔，覆盖从零开始的首片以及最后一个不足整组的区间。
     */
    @Test
    void completesOneMillionShardsWithSampledHistory() {
        int count = 1_000_000;
        int interval = 1024;
        var options = new ScheduleProperties();
        options.setShardHistorySample(interval);
        var template = JobExecutionDetail.builder().executionId("million").jobId("scan.objects").build();
        var batch = new ShardBatch(template, count, null, options);
        int sampled = 0;
        /*
         * 只持有当前片，正常路径只进行编号和采样位置的数值比较。
         * 固定循环上界，若游标在计划数量后仍继续产出，由循环外的断言发现。
         */
        for (int index = 0; index < count; index++) {
            var event = batch.next();
            if (event == null || event.getShardIndex() != index || event.getShardCount() != count) {
                fail("游标未按计划生成分片 " + index);
            }
            if (!event.isSampledOut()) {
                if (index != sampled * interval) {
                    fail("采样位置与分片编号不符 " + index);
                }
                sampled++;
            }
            batch.complete(event, SUCCESS);
        }
        assertEquals(977, sampled);
        assertFalse(batch.hasNext());
        assertNull(batch.next());
        assertTrue(batch.successfulOrStopped());
        var result = batch.snapshot(true);
        assertEquals("million", result.getBatchId());
        assertEquals(SUCCESS, result.getStatus());
        assertEquals(count, result.getTotal());
        assertEquals(count, result.getSuccess());
        assertEquals(0, result.getInFlight());
        assertEquals(0, result.getSkipped());
        assertTrue(result.getRate() > 0);
    }

    /**
     * 补跑最大编号时，直接领取指定片，保留原分片总数并强制记录通常会被采样跳过的明细。
     * 这一批计划只有一片，其余编号不应计为跳过。
     */
    @Test
    void alwaysSamplesTheSelectedShardAndCountsOnlyItsExecution() {
        var options = new ScheduleProperties();
        options.setShardHistorySample(1024);
        int count = ScheduleConstants.MAX_SHARD_COUNT;
        var template = JobExecutionDetail.builder().executionId("replay").build();
        var batch = new ShardBatch(template, count, count - 1, options);
        var event = batch.next();
        assertEquals(count - 1, event.getShardIndex());
        assertEquals(count, event.getShardCount());
        assertFalse(event.isSampledOut());
        assertNull(batch.next());
        batch.complete(event, SUCCESS);
        var result = batch.snapshot(true);
        assertEquals(1, result.getTotal());
        assertEquals(1, result.getSuccess());
        assertEquals(0, result.getSkipped());
    }

    /**
     * 首次失败后成功重置连续计数，随后超时和拒绝触发保护。
     * 最后一个在途成功回传应正常计数，同时保持停止派发，未领取的片只在批次结束时计入跳过。
     */
    @Test
    void drainsInFlightResultsWithoutReopeningATrippedBatch() {
        var options = new ScheduleProperties();
        options.setShardFailureThreshold(2);
        var template = JobExecutionDetail.builder().executionId("mixed").build();
        var batch = new ShardBatch(template, 10, null, options);
        batch.capacity(true, 2, 3);
        batch.complete(batch.next(), FAILED);
        batch.complete(batch.next(), SUCCESS);
        var slow = batch.next();
        batch.complete(batch.next(), TIMEOUT);
        assertTrue(batch.hasNext());
        batch.complete(batch.next(), REJECTED);
        assertFalse(batch.hasNext());
        var draining = batch.snapshot(false);
        assertEquals(1, draining.getInFlight());
        assertEquals(0, draining.getSkipped());

        batch.complete(slow, SUCCESS);
        assertNull(batch.next());
        assertFalse(batch.successfulOrStopped());
        var result = batch.snapshot(true);
        assertEquals(FAILED, result.getStatus());
        assertEquals(2, result.getSuccess());
        assertEquals(1, result.getFailed());
        assertEquals(1, result.getTimeout());
        assertEquals(1, result.getRejected());
        assertEquals(0, result.getInFlight());
        assertEquals(5, result.getSkipped());
        assertEquals(draining.getLastError(), result.getLastError());
    }
}
