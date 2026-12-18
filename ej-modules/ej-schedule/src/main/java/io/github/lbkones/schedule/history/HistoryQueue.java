package io.github.lbkones.schedule.history;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/**
 * 中心和 Worker 共用的有界异步事件队列。满载时仅允许 Worker 分片终态同步回传。
 * 中心单线程按批落库，Worker 可多线程独立上报，由中心处理乱序。
 * 每个实例独占守护线程，随所属 JobHistory 一起关闭。
 */
@Slf4j
final class HistoryQueue implements AutoCloseable {
    private static final String CONSUMER_PREFIX = "easy4j-job-history-";
    private static final int MAX_PARAMETER_LENGTH = 32 * 1024;
    private static final long IDLE_WAIT_NANOS = TimeUnit.MILLISECONDS.toNanos(100);
    private static final long WARNING_INTERVAL_MILLIS = 30_000L;
    private static final long SHUTDOWN_DRAIN_NANOS = TimeUnit.SECONDS.toNanos(2);

    private final ConcurrentLinkedQueue<JobExecutionDetail> queue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicInteger cursor = new AtomicInteger();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong nextWarning = new AtomicLong();
    private final int capacity;
    private final int batchSize;
    private final Consumer<List<JobExecutionDetail>> sink;
    private final Thread[] consumers;
    private volatile boolean closed;
    private volatile boolean stopped;

    /**
     * 建立队列并启动后台消费者。一个消费者只持有一个尚未提交的批次。
     *
     * @param capacity 等待消费的事件数上限，至少为 1
     * @param batchSize 每次最多交给写入端的事件数，必须为正数
     * @param concurrency 消费线程数，必须为正数
     * @param sink 每批事件的同步写入端，不得保留传入的可复用列表
     */
    HistoryQueue(int capacity, int batchSize, int concurrency, Consumer<List<JobExecutionDetail>> sink) {
        this.capacity = Math.max(1, capacity);
        this.batchSize = batchSize;
        this.sink = sink;
        this.consumers = new Thread[concurrency];
        for (int i = 0; i < consumers.length; i++) {
            consumers[i] = Easy4jThreads.startThread(this::consume, CONSUMER_PREFIX + i, true);
        }
    }

    /**
     * 不等待空位。原子计数包含预留但尚未入队的事件，避免调用线性复杂度的队列大小方法。
     *
     * @param detail 调用线程正在维护的执行信息，提交后允许继续更新
     */
    void offer(JobExecutionDetail detail) {
        offer(detail, false);
    }

    /**
     * 提交一次执行快照。Worker 分片终态在队列满载时直接回传，避免中心因丢失完成信号
     * 而长期占用槽位。同步调用仅限原本就支持并行发送的 Worker，不在中心生产者线程写库。
     *
     * @param detail 业务线程持有的非空流水
     * @param directOnFull 是否允许在队列满载时占用当前 Worker 工作线程执行回传
     */
    void offer(JobExecutionDetail detail, boolean directOnFull) {
        int count = pending.getAndIncrement();
        if (closed || count >= capacity) {
            pending.decrementAndGet();
            if (!closed && directOnFull) {
                try {
                    sink.accept(List.of(snapshot(detail)));
                    return;
                } catch (RuntimeException failure) {
                    log.warn("Worker 分片终态同步回传失败，流水={}", detail.getExecutionId(), failure);
                }
            }
            dropped.incrementAndGet();
            return;
        }
        queue.offer(snapshot(detail));
        /*
         * 队列深度为零时也可能有阻塞中的 RPC，轮转唤醒空闲线程，避免总是选到同一消费者。
         */
        int index = consumers.length == 1 ? 0 : Math.floorMod(cursor.getAndIncrement(), consumers.length);
        LockSupport.unpark(consumers[index]);
    }

    /**
     * 异步队列和满载回传共用同一份字段长度预算，避免积压时长期保留大对象。
     *
     * @param detail 仍可能由业务线程修改的执行信息
     * @return 只复制不可变字符串与标量的独立快照
     */
    private static JobExecutionDetail snapshot(JobExecutionDetail detail) {
        return detail.toBuilder()
                .parameters(limit(detail.getParameters(), MAX_PARAMETER_LENGTH))
                .executionLog(limit(detail.getExecutionLog(), JobLog.MAX_LENGTH))
                .build();
    }

    /**
     * 按数据库和通信的日志预算限制单个大字段，避免截断 UTF-16 代理对。
     *
     * @param value 原始参数或日志，允许为空
     * @param max 最大 UTF-16 代码单元数，至少为 2
     * @return 保留空值，超长时使用省略号标记
     */
    private static String limit(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        int end = Character.isHighSurrogate(value.charAt(max - 2)) ? max - 2 : max - 1;
        return StrUtil.subPre(value, end) + "…";
    }

    /**
     * 在后台写库或回传事件，失败后释放本批并继续消费。满载时的分片终态同步回传不进入此队列。
     * 队列为空时限时休眠，生产者可提前唤醒，关闭时尝试处理已预留的事件。
     */
    private void consume() {
        List<JobExecutionDetail> batch = new ArrayList<>(batchSize);
        while (!stopped && (!closed || pending.get() > 0)) {
            if (Thread.interrupted() && closed) {
                break;
            }
            for (int i = 0; i < batchSize; i++) {
                JobExecutionDetail event = queue.poll();
                if (event == null) {
                    break;
                }
                pending.decrementAndGet();
                batch.add(event);
            }
            if (batch.isEmpty()) {
                LockSupport.parkNanos(IDLE_WAIT_NANOS);
                continue;
            }
            try {
                sink.accept(batch);
            } catch (RuntimeException e) {
                dropped.addAndGet(batch.size());
                /*
                 * 写入故障时限制告警频率，避免批量异常拖垮日志系统，日志不携带任务参数。
                 */
                long now = SystemClock.now();
                long next = nextWarning.get();
                if (now >= next && nextWarning.compareAndSet(next, now + WARNING_INTERVAL_MILLIS)) {
                    log.warn("任务执行明细异步写入失败，本次丢弃 {} 条，累计丢弃 {} 条", batch.size(), dropped(), e);
                }
            } finally {
                batch.clear();
            }
        }
    }

    /**
     * 统计队列已满、关闭和异步写入失败造成的损失。
     *
     * @return 当前进程中此队列累计丢弃的事件数
     */
    long dropped() {
        return dropped.get();
    }

    /**
     * 停止接收并最多等待两秒排空，超过时限中断后台线程。
     * 受阻的数据库或 RPC 驱动仍需依靠其自身的调用超时释放资源。
     */
    @Override
    public void close() {
        closed = true;
        long deadline = SystemClock.nanoTime() + SHUTDOWN_DRAIN_NANOS;
        for (Thread consumer : consumers) {
            LockSupport.unpark(consumer);
        }
        for (Thread consumer : consumers) {
            try {
                TimeUnit.NANOSECONDS.timedJoin(consumer, deadline - SystemClock.nanoTime());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (consumer.isAlive()) {
                stopped = true;
                consumer.interrupt();
            }
        }
    }
}
