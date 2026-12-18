package io.github.lbkones.schedule.dispatch;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.pure.time.SystemClock;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 当前 Quartz 触发独占的分片游标和进度。只在工作线程领取下一片和合并回传，
 * 控制台线程可以读取快照或停止继续领取。锁内只操作内存，不能调用业务、访问注册库或等待 RPC。
 * 常驻状态与计划分片数无关，批次结束后由中心释放模板。
 */
final class ShardBatch {
    private final JobExecutionDetail template;
    private final int shardCount;
    private final int first;
    private final int total;
    private final int sample;
    private final int failureThreshold;
    private final long startNanos = SystemClock.nanoTime();
    private int issued;
    private int success;
    private int failed;
    private int rejected;
    private int timeout;
    private int consecutiveFailures;
    private int retries;
    private int parallelism = 1;
    private int workers;
    private boolean remote;
    private boolean stop;
    private boolean tripped;
    private boolean deferred;
    private String lastError;

    /**
     * 根据已校验的任务定义创建游标。单片补跑仍使用原取模基数，并强制保留该片的执行历史。
     *
     * @param template 已生成批次号的触发模板，仅保存一份业务参数
     * @param shardCount 定义分片总数，大于 1
     * @param selected 仅补跑的编号，完整批次为空
     * @param options 所属中心的启动配置
     */
    ShardBatch(JobExecutionDetail template, int shardCount, Integer selected, ScheduleProperties options) {
        this.template = template;
        this.shardCount = shardCount;
        this.first = selected == null ? 0 : selected;
        this.total = selected == null ? shardCount : 1;
        this.sample = selected == null ? options.getShardHistorySample() : 1;
        this.failureThreshold = options.getShardFailureThreshold();
    }

    /**
     * 按编号惰性创建一个独立流水。停止请求与领取操作线性化，已领取的片仍可正常收尾。
     *
     * @return 当前片，已停止、触发连续失败保护或全部领完时返回空
     */
    synchronized JobExecutionDetail next() {
        if (!hasNext()) {
            return null;
        }
        int index = first + issued++;
        return template.toBuilder()
                .batchId(template.getExecutionId())
                .executionId(UUID.randomUUID().toString())
                .shardIndex(index)
                .shardCount(shardCount)
                .sampledOut(index % sample != 0)
                .startedAt(SystemClock.now())
                .build();
    }

    /**
     * 判断本批是否还能领取新的分片。
     *
     * @return 仍有未领取的编号且没有停止或熔断时为真
     */
    synchronized boolean hasNext() {
        return issued < total && !stop && !tripped;
    }

    /**
     * 接收控制台停止请求。仅阻止后续派发，不把已受理的片伪装为取消。
     *
     * @return 已没有后续工作或重复请求时为假
     */
    synchronized boolean stop() {
        if (!hasNext()) {
            return false;
        }
        stop = true;
        notifyAll();
        return true;
    }

    /**
     * 在明确未受理时限时退避。控制台停止时立即唤醒，不持锁执行网络操作。
     *
     * @param delayMillis 本次退避时长，单位毫秒，必须为正数
     * @return 可以继续尝试时为真
     * @throws InterruptedException 中心关闭或执行线程被中断
     */
    synchronized boolean backoff(int delayMillis) throws InterruptedException {
        if (!stop) {
            wait(delayMillis);
        }
        if (stop) {
            return false;
        }
        retries++;
        return true;
    }

    /**
     * 发布当前路由与并发预算，无需等到第一片完成即可在控制台查看。
     *
     * @param remote 是否由 Worker 执行
     * @param workers 当前兼容节点数，本机为零
     * @param parallelism 当前允许的最大在途数量
     */
    synchronized void capacity(boolean remote, int workers, int parallelism) {
        this.remote = remote;
        this.workers = workers;
        this.parallelism = parallelism;
    }

    /**
     * 按本机结束或远程完成的实际顺序统计终态。任何成功均重置连续故障计数，
     * 一旦达到阈值只排空已发出的调用，即使后续返回成功也不重新开启派发。
     *
     * @param event 已领取的分片快照
     * @param status 唯一终态，取自执行端或中心超时、拒绝判定
     */
    synchronized void complete(JobExecutionDetail event, String status) {
        switch (status) {
            case JobExecutionDetail.SUCCESS -> {
                success++;
                consecutiveFailures = 0;
                return;
            }
            case JobExecutionDetail.TIMEOUT -> timeout++;
            case JobExecutionDetail.REJECTED -> rejected++;
            default -> failed++;
        }
        if (!tripped) {
            lastError = "分片 " + event.getShardIndex() + " " + status;
            if (failureThreshold > 0 && ++consecutiveFailures >= failureThreshold) {
                abort("连续 " + failureThreshold + " 片未成功，已停止派发，最后" + lastError);
            }
        }
    }

    /**
     * 批次级错误只保留一个原因，不为海量未执行的编号分别生成失败记录。
     *
     * @param reason 不包含业务参数及底层异常的可公开原因
     */
    synchronized void abort(String reason) {
        tripped = true;
        lastError = reason;
    }

    /**
     * 标记未受理的一次性任务已由 Quartz 延后，后续触发将分配新批次号。
     */
    synchronized void defer() {
        deferred = true;
    }

    /**
     * 控制台停止优先于原始一次性任务的等待重排。
     *
     * @return 已收到停止请求时为真
     */
    synchronized boolean stopped() {
        return stop;
    }

    /**
     * 读取批次完成情况，不能用历史表中采样后的成功数作为整体结论。
     *
     * @return 全片成功或者已主动停止时为真
     */
    synchronized boolean successfulOrStopped() {
        return success == total || stop;
    }

    /**
     * 在一个临界区复制统计值。执行中未派发的片仍是待处理，结束后才计入跳过。
     *
     * @param finished 已完成最终收尾时为真
     * @return 不持有触发模板的只读快照
     */
    synchronized ShardBatchStatus snapshot(boolean finished) {
        int done = success + failed + rejected + timeout;
        String status = stop ? "STOPPING" : "RUNNING";
        if (finished) {
            if (deferred) {
                status = "DEFERRED";
            } else if (stop) {
                status = "STOPPED";
            } else {
                status = success == total ? "SUCCESS" : "FAILED";
            }
        }
        long elapsedMillis = Math.max(1, TimeUnit.NANOSECONDS.toMillis(SystemClock.nanoTime() - startNanos));
        return ShardBatchStatus.builder()
                .batchId(template.getExecutionId())
                .jobId(template.getJobId())
                .handler(template.getHandler())
                .remote(remote)
                .shardCount(shardCount)
                .total(total)
                .startedAt(template.getStartedAt())
                .finishedAt(finished ? SystemClock.now() : null)
                .status(status)
                .success(success)
                .failed(failed)
                .rejected(rejected)
                .timeout(timeout)
                .skipped(finished ? total - issued : 0)
                .inFlight(issued - done)
                .parallelism(parallelism)
                .workers(workers)
                .retries(retries)
                .rate(done * 1000.0 / elapsedMillis)
                .lastError(lastError)
                .build();
    }
}
