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
package io.github.lbkones.redis;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import org.springframework.context.ApplicationContext;

import java.lang.ref.WeakReference;
import java.util.function.Supplier;

/**
 * 保存单个缓存实例的累计事件。记录事件时仅更新本地计数，
 * 快照读取和事件写入在同一同步边界内完成。
 */
final class RedisCacheObservation {
    enum Metric {
        CALLS, CALL_DONE, CALL_NANOS, LOOKUPS, ELIGIBLE, HIT, EMPTY_HIT, MISS, READ_ERROR, BYPASS,
        REDIS_READ_NANOS, REDIS_READ_COUNT,
        LOAD, LOAD_MISS, LOAD_REDIS_ERROR, LOAD_CIRCUIT, LOAD_DISABLED, LOAD_NO_KEY, LOAD_REFRESH,
        LOAD_EMPTY, LOAD_ERROR, LOAD_NANOS, LOAD_DONE, WRITE, BACKFILL, WRITE_OK, WRITE_ERROR, WRITE_SKIPPED,
        BACKFILL_ERROR, BACKFILL_OK, BACKFILL_SKIPPED,
        WRITE_NANOS, REDIS_WRITE_COUNT,
        EVICT, EVICT_ERROR, CIRCUIT_OPEN, PROBE_OK, PROBE_ERROR
    }

    private final long[] counts = new long[Metric.values().length];
    private final String type;
    private volatile String name;
    private volatile String circuit;
    private volatile boolean registered;
    private volatile WeakReference<ApplicationContext> checkedContext = new WeakReference<>(null);

    /**
     * 为长期使用的缓存实例准备统计。
     *
     * @param name 应用配置的缓存名称
     * @param type 普通或降级缓存
     */
    RedisCacheObservation(String name, String type) {
        this.name = StrUtil.blankToDefault(name, type);
        this.type = type;
        circuit = "fallback".equals(type) ? "closed" : null;
    }

    /**
     * 用工厂的注册名覆盖显示名称，限制长度以便输出快照。
     *
     * @param alias 用户指定的缓存名称
     */
    void name(String alias) {
        if (StrUtil.isNotBlank(alias)) {
            this.name = alias;
        }
    }

    /**
     * 延迟向所属应用登记缓存，覆盖业务代码直接创建的实例。
     * 隔离统计查询错误，缓存操作可独立完成。
     *
     * @return 监控启用时返回单调时钟，未登记时返回空
     */
    Long start() {
        if (!registered) {
            try {
                ApplicationContext context = Easy4j.currentApplicationContext();
                if (context != null && context != checkedContext.get()) {
                    synchronized (this) {
                        if (!registered && context != checkedContext.get()) {
                            RedisMonitorService monitor = context.getBeanProvider(RedisMonitorService.class).getIfUnique();
                            registered = monitor != null && monitor.register(this);
                            checkedContext = new WeakReference<>(context);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                /*
                 * 独立调用或应用关闭期间可能没有可用的 Spring 上下文。
                 */
            }
        }
        return registered ? SystemClock.nanoTime() : null;
    }

    /**
     * 为装配完成的缓存登记所属采集器。
     *
     * @param monitor 当前应用的采集器，可为空
     */
    void bind(RedisMonitorService monitor) {
        if (monitor != null) {
            registered = monitor.register(this);
        }
    }

    /**
     * 记录缓存调用整体耗时，包含可能发生的加载和回填。
     *
     * @param <T> 调用的结果类型
     * @param operation 缓存调用
     * @return 调用的结果
     */
    <T> T measureCall(Supplier<T> operation) {
        Long started = start();
        if (started == null) {
            return operation.get();
        }
        try {
            return operation.get();
        } finally {
            synchronized (this) {
                add(Metric.CALL_DONE, 1);
                add(Metric.CALL_NANOS, SystemClock.nanoTime() - started);
            }
        }
    }

    /**
     * 记录一次读取的所有逻辑结果。批量读取按实际去重查找项计数。
     *
     * @param started 读取开始时间，监控关闭时可为空
     * @param hit 正常命中数
     * @param emptyHit 空结果命中数
     * @param miss 未命中数
     * @param error Redis 读错误项数
     * @param bypass 跳过 Redis 的逻辑项数
     * @param eligible 本次可以调用加载函数的项数
     */
    void read(Long started, int hit, int emptyHit, int miss, int error, int bypass, int eligible) {
        if (started == null) {
            return;
        }
        synchronized (this) {
            int attempted = hit + emptyHit + miss + error;
            add(Metric.CALLS, 1);
            add(Metric.LOOKUPS, attempted);
            add(Metric.ELIGIBLE, eligible);
            add(Metric.HIT, hit);
            add(Metric.EMPTY_HIT, emptyHit);
            add(Metric.MISS, miss);
            add(Metric.READ_ERROR, error);
            add(Metric.BYPASS, bypass);
            if (attempted > 0) {
                add(Metric.REDIS_READ_COUNT, 1);
                add(Metric.REDIS_READ_NANOS, SystemClock.nanoTime() - started);
            }
        }
    }

    /**
     * 在实际调用加载函数前记录回源尝试及其触发原因。
     *
     * @param reason 触发原因
     * @return 单调时钟，监控未启用时为空
     */
    Long beginLoad(Metric reason) {
        Long start = start();
        if (start != null) {
            synchronized (this) {
                add(Metric.LOAD, 1);
                add(reason, 1);
            }
        }
        return start;
    }

    /**
     * 登记一次加载结果和对应触发原因。
     *
     * @param started 实际加载开始时间，监控关闭时可为空
     * @param empty 是否返回空结果
     * @param failed 是否抛出异常
     */
    void loaded(Long started, boolean empty, boolean failed) {
        if (started == null) {
            return;
        }
        synchronized (this) {
            add(Metric.LOAD_DONE, 1);
            add(Metric.LOAD_NANOS, SystemClock.nanoTime() - started);
            add(Metric.LOAD_EMPTY, empty ? 1 : 0);
            add(Metric.LOAD_ERROR, failed ? 1 : 0);
        }
    }

    /**
     * 记录写入、回填或失效的完成状态。
     *
     * @param started 操作开始时间，监控关闭时可为空
     * @param action 操作类别
     * @param result 操作结果，主动失效成功时可为空
     * @param count 操作涉及的项数
     */
    void write(Long started, Metric action, Metric result, int count) {
        if (started == null) {
            return;
        }
        synchronized (this) {
            add(action, count);
            if (result != null) {
                add(result, count);
            }
            if (action == Metric.BACKFILL && result != null) {
                add(result == Metric.WRITE_OK ? Metric.BACKFILL_OK
                        : result == Metric.WRITE_ERROR ? Metric.BACKFILL_ERROR : Metric.BACKFILL_SKIPPED, count);
            }
            if (action != Metric.EVICT && result != Metric.WRITE_SKIPPED) {
                add(Metric.REDIS_WRITE_COUNT, 1);
                add(Metric.WRITE_NANOS, SystemClock.nanoTime() - started);
            }
        }
    }

    /**
     * 更新熔断状态和探测事件。
     *
     * @param state 已生效状态
     * @param event 对应的累计事件，无事件时为空
     */
    synchronized void circuit(String state, Metric event) {
        circuit = state;
        if (event != null) {
            add(event, 1);
        }
    }

    /**
     * 生成一份不可被后续缓存写入修改的快照。
     *
     * @return 当前名称、类型、熔断状态和累计计数
     */
    synchronized Snapshot snapshot() {
        return new Snapshot(name.substring(0, Math.min(96, name.length())), type, circuit, counts.clone());
    }

    /**
     * 在持有实例监视器的情况下累加某个指标。
     *
     * @param metric 目标指标
     * @param value 增量
     */
    private void add(Metric metric, long value) {
        counts[metric.ordinal()] += value;
    }

    /**
     * 单个缓存实例的计数快照，由采样器独占计数数组。
     *
     * @param name 缓存名称
     * @param type 缓存类型
     * @param circuit 熔断状态
     * @param counts 累计计数
     */
    record Snapshot(String name, String type, String circuit, long[] counts) {
    }
}
