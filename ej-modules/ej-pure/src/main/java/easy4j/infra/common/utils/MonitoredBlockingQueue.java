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
package easy4j.infra.common.utils;

import java.util.concurrent.BlockingQueue;

/**
 * 保留原包中的监控阻塞队列与指标快照类型，队列操作和统计由 ej-pure 实现。
 *
 * @param <T> 队列元素类型
 */
public class MonitoredBlockingQueue<T> extends io.github.lbkones.pure.concurrent.MonitoredBlockingQueue<T> {

    /**
     * 包装待观察的阻塞队列。
     *
     * @param target 非空底层阻塞队列
     */
    public MonitoredBlockingQueue(BlockingQueue<T> target) {
        super(target);
    }

    /**
     * 按旧队列 API 的返回类型提供本次观测结果。
     *
     * @return 原包下的队列指标快照
     */
    @Override
    public QueueMetrics getMetrics() {
        return new QueueMetrics(super.getMetrics());
    }

    /**
     * 保留原包中可直接导入的嵌套队列指标类型。
     */
    public static class QueueMetrics extends io.github.lbkones.pure.concurrent.MonitoredBlockingQueue.QueueMetrics {

        /**
         * 按给定观测值创建指标快照。
         *
         * @param currentSize       当前元素数
         * @param remainingCapacity 当前剩余容量
         * @param enqueueCount      已统计的累计入队数
         * @param dequeueCount      已统计的累计出队数
         * @param maxSize           成功入队后观测到的最大元素数
         */
        public QueueMetrics(int currentSize, int remainingCapacity,
                            long enqueueCount, long dequeueCount, long maxSize) {
            super(currentSize, remainingCapacity, enqueueCount, dequeueCount, maxSize);
        }

        /**
         * 将纯 JDK 实现的快照转换为旧包返回的类型。
         *
         * @param metrics 非空原快照
         */
        private QueueMetrics(io.github.lbkones.pure.concurrent.MonitoredBlockingQueue.QueueMetrics metrics) {
            super(metrics);
        }
    }
}
