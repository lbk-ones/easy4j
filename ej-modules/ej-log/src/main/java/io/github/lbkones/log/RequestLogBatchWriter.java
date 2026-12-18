/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.log;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.base.starter.env.Easy4j;
import org.springframework.context.ApplicationContext;
import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * 有界队列中的完成日志由单个线程批量写入。
 */
@Slf4j
public class RequestLogBatchWriter implements AutoCloseable {
    private final ArrayBlockingQueue<SysLogRecord> queue;
    private final int batchSize;
    private final long flushMillis;
    private final Thread worker;
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final LongAdder accepted = new LongAdder();
    private final LongAdder rejected = new LongAdder();
    private final LongAdder written = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder batches = new LongAdder();
    private final LongAdder writeNanos = new LongAdder();
    private final Consumer<List<SysLogRecord>> batchInsert;
    private final Consumer<SysLogRecord> singleInsert;

    /**
     * 从当前应用读取批量日志参数，并记录写入工作线程所属的应用。
     */
    public RequestLogBatchWriter() {
        this(EjLogProperties.current().getBatch(), Easy4j.currentApplicationContext());
    }

    /**
     * 创建使用指定批量配置的写入器；批量写入与回退单条写入均使用所属应用的上下文。
     *
     * @param batch 请求日志队列、批次大小和刷写间隔配置
     * @param owner 负责当前资源的应用上下文
     */
    private RequestLogBatchWriter(EjLogProperties.Batch batch, ApplicationContext owner) {
        this(batch.getQueueSize(), batch.getSize(), batch.getFlushMillis(),
                // 批量写入和单条回退都在创建写入器的应用上下文中执行。
                records -> {
                    try (var scope = Easy4j.useApplicationContext(owner)) {
                        DbLog.insertRequestBatch(records);
                    }
                }, record -> {
                    try (var scope = Easy4j.useApplicationContext(owner)) {
                        DbLog.insertRequestIfMissing(record);
                    }
                });
    }

    RequestLogBatchWriter(int capacity, int batchSize, long flushMillis,
                          Consumer<List<SysLogRecord>> batchInsert, Consumer<SysLogRecord> singleInsert) {
        this.batchSize = Math.max(1, batchSize);
        this.flushMillis = Math.min(10_000, Math.max(10, flushMillis));
        this.batchInsert = batchInsert;
        this.singleInsert = singleInsert;
        queue = new ArrayBlockingQueue<>(Math.max(1, capacity));
        worker = Easy4jThreads.startThread(this::run, "easy4j-request-log-batch", true);
    }

    /**
     * 提交与关闭串行化，保证关闭后不会遗留新入队的数据。
     */
    public synchronized boolean submit(SysLogRecord record) {
        if (!accepting.get() || !queue.offer(record)) {
            rejected.increment();
            return false;
        }
        accepted.increment();
        return true;
    }

    public Map<String, Long> metrics() {
        return Map.of("queued", (long) queue.size(), "accepted", accepted.sum(), "rejected", rejected.sum(),
                "written", written.sum(), "failed", failed.sum(), "batches", batches.sum(),
                "writeNanos", writeNanos.sum());
    }

    private void run() {
        while (accepting.get() || !queue.isEmpty()) {
            try {
                SysLogRecord first = queue.poll(flushMillis, TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                List<SysLogRecord> records = new ArrayList<>(batchSize);
                records.add(first);
                long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(flushMillis);
                // 数量不足时短暂等待，将连续到达的请求合并成批次。
                while (records.size() < batchSize) {
                    queue.drainTo(records, batchSize - records.size());
                    long remaining = deadline - System.nanoTime();
                    if (records.size() >= batchSize || remaining <= 0 || !accepting.get()) {
                        break;
                    }
                    SysLogRecord next = queue.poll(remaining, TimeUnit.NANOSECONDS);
                    if (next == null) {
                        break;
                    }
                    records.add(next);
                }
                write(records);
            } catch (InterruptedException e) {
                // 关闭时唤醒线程，继续处理队列中已接收的记录。
            } catch (Throwable e) {
                log.error("请求日志批处理线程异常", e);
            }
        }
    }

    private void write(List<SysLogRecord> records) {
        long started = System.nanoTime();
        batches.increment();
        try {
            batchInsert.accept(records);
            written.add(records.size());
        } catch (Exception e) {
            log.warn("请求日志批量写入失败，逐条重试", e);
            for (SysLogRecord record : records) {
                try {
                    singleInsert.accept(record);
                    written.increment();
                } catch (Exception failure) {
                    failed.increment();
                    log.error("请求日志写入失败，id={}", record.getId(), failure);
                }
            }
        } finally {
            writeNanos.add(System.nanoTime() - started);
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            accepting.set(false);
        }
        try {
            worker.join(TimeUnit.SECONDS.toMillis(30));
            if (worker.isAlive()) {
                log.warn("请求日志线程在关闭等待时间内未结束，队列剩余 {} 条", queue.size());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
