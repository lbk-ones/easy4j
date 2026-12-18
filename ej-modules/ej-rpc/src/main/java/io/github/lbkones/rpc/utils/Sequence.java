/*
 * Copyright (c) 2011-2025, baomidou (jobob@qq.com).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.rpc.utils;

import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 分布式高效有序 ID 生产黑科技(sequence)
 *
 * <p>优化开源项目：<a href="https://gitee.com/yu120/sequence">sequence</a></p>
 *
 * @author hubin
 * @since 2016-08-18
 */
public class Sequence {
    /**
     * 允许暂时等待时钟恢复的最大回拨毫秒数。
     */
    private static final long MAX_CLOCK_ROLLBACK_MILLIS = 5L;
    /**
     * 等待时钟恢复时按实际回拨时长加倍等待。
     */
    private static final int CLOCK_RECOVERY_FACTOR = 2;
    /**
     * 新毫秒内序列号随机起始下界，包含该值。
     */
    private static final long SEQUENCE_START_MIN = 1L;
    /**
     * 新毫秒内序列号随机起始上界，不包含该值。
     */
    private static final long SEQUENCE_START_LIMIT = 3L;
    /**
     * 进程号过小时可能处于独立 PID 命名空间，使用随机数代替。
     */
    private static final int MIN_PROCESS_ID = 10;
    /**
     * 容器回退所采用的随机进程号上界，不含上界。
     */
    private static final int PROCESS_ID_LIMIT = 4_194_304;
    /**
     * 进程与机房标识的散列只取低十六位。
     */
    private static final int WORKER_HASH_MASK = 0xffff;
    /**
     * 由 MAC 地址末两字节提取机房标识前需移除的低位数。
     */
    private static final int MAC_SHIFT = 6;


    /**
     * 自动寻找网卡时,默认启动最大时间间隔,超过这个初始化时间打印warn日志
     *
     * @since 3.5.6
     */
    public static long MAX_START_INTERVAL_TIME = TimeUnit.SECONDS.toNanos(5);

    private static final Logger logger = LoggerFactory.getLogger(Sequence.class);
    /**
     * 时间起始标记点，作为基准，一般取系统的最近时间（一旦确定不能变动）
     */
    private static final long twepoch = 1288834974657L;
    /**
     * 机器标识位数
     */
    private static final long workerIdBits = 5L;
    private static final long datacenterIdBits = 5L;
    private final long maxWorkerId = ~(-1L << workerIdBits);
    private final long maxDatacenterId = ~(-1L << datacenterIdBits);
    /**
     * 毫秒内自增位
     */
    private static final long sequenceBits = 12L;
    private final long workerIdShift = sequenceBits;
    private final long datacenterIdShift = sequenceBits + workerIdBits;
    /**
     * 时间戳左移动位
     */
    private static final long timestampLeftShift = sequenceBits + workerIdBits + datacenterIdBits;
    private final long sequenceMask = -1L ^ (-1L << sequenceBits);

    private final long workerId;

    /**
     * 数据标识 ID 部分
     */
    private final long datacenterId;
    /**
     * 并发控制
     */
    private long sequence = 0L;
    /**
     * 上次生产 ID 时间戳
     */
    private long lastTimestamp = -1L;
    /**
     * IP 地址
     */
    private InetAddress inetAddress;

    public Sequence(InetAddress inetAddress) {
        this.inetAddress = inetAddress;
        long start = System.nanoTime();
        this.datacenterId = getDatacenterId(maxDatacenterId);
        this.workerId = getMaxWorkerId(datacenterId, maxWorkerId);
        long end = System.nanoTime();
        if (end - start > Sequence.MAX_START_INTERVAL_TIME) {
            // 一般这里启动慢,是未指定inetAddress时出现,请查看本机hostname,将本机hostname写入至本地系统hosts文件之中进行解析
            logger.warn("Initialization Sequence Very Slow! Get datacenterId:" + this.datacenterId + " workerId:" + this.workerId);
        } else {
            initLog();
        }
    }

    private void initLog() {
        if (logger.isDebugEnabled()) {
            logger.debug("Initialization Sequence datacenterId:" + this.datacenterId + " workerId:" + this.workerId);
        }
    }

    /**
     * 有参构造器
     *
     * @param workerId     工作机器 ID
     * @param datacenterId 序列号
     */
    public Sequence(long workerId, long datacenterId) {
        Assert.isFalse(workerId > maxWorkerId || workerId < 0,
            String.format("worker Id can't be greater than %d or less than 0", maxWorkerId));
        Assert.isFalse(datacenterId > maxDatacenterId || datacenterId < 0,
            String.format("datacenter Id can't be greater than %d or less than 0", maxDatacenterId));
        this.workerId = workerId;
        this.datacenterId = datacenterId;
        initLog();
    }

    /**
     * 反解id的时间戳部分
     */
    public static long parseIdTimestamp(long id) {
        return (id >> timestampLeftShift) + twepoch;
    }

    /**
     * 数据标识id部分
     */
    protected long getDatacenterId(long maxDatacenterId) {
        long id = 0L;
        try {
            if (null == this.inetAddress) {
                if (logger.isDebugEnabled()) {
                    logger.debug("Use localhost address ");
                }
                this.inetAddress = InetAddress.getLocalHost();
            }
            if (logger.isDebugEnabled()) {
                logger.debug("Get " + inetAddress + " network interface ");
            }
            NetworkInterface network = NetworkInterface.getByInetAddress(this.inetAddress);
            if (logger.isDebugEnabled()) {
                logger.debug("Get network interface info: " + network);
            }
            if (null == network) {
                logger.warn("Unable to get network interface for " + inetAddress);
                id = 1L;
            } else {
                byte[] mac = network.getHardwareAddress();
                if (null != mac) {
                    int lowByte = Byte.toUnsignedInt(mac[mac.length - Short.BYTES]);
                    int highByte = Byte.toUnsignedInt(mac[mac.length - 1]);
                    id = (lowByte | (highByte << Byte.SIZE)) >> MAC_SHIFT;
                    id = id % (maxDatacenterId + 1);
                }
            }
        } catch (Exception e) {
            logger.warn(" getDatacenterId: " + e.getMessage());
        }
        return id;
    }

    /**
     * 获取下一个 ID
     *
     * @return 下一个 ID
     */
    public synchronized long nextId() {
        long timestamp = timeGen();
        /*
         * 小幅回拨允许等待，超过阈值时拒绝发号，避免重复使用已经生成的时间戳。
         */
        if (timestamp < lastTimestamp) {
            long offset = lastTimestamp - timestamp;
            if (offset <= MAX_CLOCK_ROLLBACK_MILLIS) {
                try {
                    wait(offset * CLOCK_RECOVERY_FACTOR);
                    timestamp = timeGen();
                    if (timestamp < lastTimestamp) {
                        throw new RuntimeException(String.format("Clock moved backwards.  Refusing to generate id for %d milliseconds", offset));
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            } else {
                throw new RuntimeException(String.format("Clock moved backwards.  Refusing to generate id for %d milliseconds", offset));
            }
        }

        if (lastTimestamp == timestamp) {
            // 相同毫秒内，序列号自增
            sequence = (sequence + 1) & sequenceMask;
            if (sequence == 0) {
                // 同一毫秒的序列数已经达到最大
                timestamp = tilNextMillis(lastTimestamp);
            }
        } else {
            // 不同毫秒内，序列号置为 1 - 2 随机数
            sequence = ThreadLocalRandom.current().nextLong(SEQUENCE_START_MIN, SEQUENCE_START_LIMIT);
        }

        lastTimestamp = timestamp;

        // 时间戳部分 | 数据中心部分 | 机器标识部分 | 序列号部分
        return ((timestamp - twepoch) << timestampLeftShift)
            | (datacenterId << datacenterIdShift)
            | (workerId << workerIdShift)
            | sequence;
    }

    protected long tilNextMillis(long lastTimestamp) {
        long timestamp = timeGen();
        while (timestamp <= lastTimestamp) {
            timestamp = timeGen();
        }
        return timestamp;
    }

    protected long timeGen() {
        return SystemClock.now();
    }

    /**
     * 获取 maxWorkerId
     */
    protected long getMaxWorkerId(long datacenterId, long maxWorkerId) {
        StringBuilder mpid = new StringBuilder();
        mpid.append(datacenterId);
        String name = ManagementFactory.getRuntimeMXBean().getName();
        if (StrUtil.isNotBlank(name)) {
            /*
             * 容器中不同进程可能获得相同的小进程号，按原有范围取随机数降低冲突概率。
             */
            int pid = Integer.parseInt(name.split(SP.AT)[0]);
            if (pid < MIN_PROCESS_ID) {
                pid = ThreadLocalRandom.current().nextInt(MIN_PROCESS_ID, PROCESS_ID_LIMIT);
            }
            mpid.append(pid);
        }
        /*
         * MAC + PID 的 hashcode 获取16个低位
         */
        return (mpid.toString().hashCode() & WORKER_HASH_MASK) % (maxWorkerId + 1);
    }
}
