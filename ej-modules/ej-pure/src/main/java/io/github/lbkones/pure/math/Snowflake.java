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
package io.github.lbkones.pure.math;

import io.github.lbkones.pure.time.SystemClock;

import java.util.concurrent.locks.LockSupport;

/**
 * 生成与现有雪花 ID 布局一致的有序标识。实例内同步分配同毫秒序号，节点编号由部署方协调。
 */
public final class Snowflake {
    private static final long EPOCH = 1288834974657L;
    private static final long MAX_SEQUENCE = 4095L;
    private final long nodeBits;
    private long lastTimestamp = -1;
    private long sequence;

    /**
     * 配置 5 位工作节点编号和 5 位机房编号。
     *
     * @param workerId 工作节点编号，取值 0 至 31
     * @param datacenterId 机房编号，取值 0 至 31
     */
    public Snowflake(long workerId, long datacenterId) {
        if (workerId < 0 || workerId > 31 || datacenterId < 0 || datacenterId > 31) {
            throw new IllegalArgumentException("雪花节点及机房编号必须介于 0 和 31");
        }
        nodeBits = (datacenterId << 17) | (workerId << 12);
    }

    /**
     * 生成下一个标识。轻微时钟回拨时继续使用最后时间戳，序号耗尽后等待下一毫秒。
     *
     * @return 新的长整数标识
     * @throws IllegalStateException 时钟回拨超过 2 秒时抛出
     */
    public synchronized long nextId() {
        long now = SystemClock.now();
        if (now < lastTimestamp) {
            if (lastTimestamp - now > 2000) {
                throw new IllegalStateException("系统时间回拨超过 2 秒");
            }
            now = lastTimestamp;
        }
        if (now == lastTimestamp) {
            if (sequence == MAX_SEQUENCE) {
                do {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IllegalStateException("等待雪花 ID 时间戳时线程被中断");
                    }
                    LockSupport.parkNanos(100_000);
                    now = SystemClock.now();
                } while (now <= lastTimestamp);
                sequence = 0;
            } else {
                sequence++;
            }
        } else {
            sequence = 0;
        }
        lastTimestamp = now;
        return ((now - EPOCH) << 22) | nodeBits | sequence;
    }

    /**
     * 生成以十进制文本表示的标识。
     *
     * @return 标识文本
     */
    public String nextIdStr() {
        return Long.toString(nextId());
    }
}
