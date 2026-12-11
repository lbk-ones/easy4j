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
package io.github.lbkones.pure.concurrent;

import java.util.Collection;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 包装已有阻塞队列，为 offer、put、poll 和 take 等常用操作记录进出队指标。
 * 阻塞、存储和线程使用方式由底层队列提供。指标用于观测，并发访问时只能作为近似值。
 *
 * @param <T> 队列元素类型
 * @author bokun.li
 * @date 2025/9/24
 */
public class MonitoredBlockingQueue<T> implements BlockingQueue<T> {
    private final BlockingQueue<T> target;
    private long enqueueCount = 0;
    private long dequeueCount = 0;
    private long maxSize = 0;

    /**
     * 包装一个由调用方持有的队列，统计从包装实例创建后开始。
     *
     * @param target 非空底层阻塞队列
     */
    public MonitoredBlockingQueue(BlockingQueue<T> target) {
        this.target = target;
    }

    /**
     * 尝试立即入队，在成功时记录入队和队列大小。
     *
     * @param t 待加入元素，取值约束由底层队列决定
     * @return 成功入队时返回 true
     */
    @Override
    public boolean offer(T t) {
        boolean result = target.offer(t);
        if (result) {
            enqueueCount++;
            updateMaxSize();
        }
        return result;
    }

    /**
     * 立即取出队首元素，在取到元素时记录出队。
     *
     * @return 移除的元素，队列为空时返回 null
     */
    @Override
    public T poll() {
        T item = target.poll();
        if (item != null) {
            dequeueCount++;
        }
        return item;
    }

    /**
     * 等待可用容量并插入元素，成功插入后记录入队。
     *
     * @param t 待加入元素，取值约束由底层队列决定
     * @throws InterruptedException 等待期间线程被中断时抛出
     */
    @Override
    public void put(T t) throws InterruptedException {
        target.put(t);
        enqueueCount++;
        updateMaxSize();
    }

    /**
     * 等待队列有元素并移除队首，成功时记录出队。
     *
     * @return 取出的队首元素
     * @throws InterruptedException 等待期间线程被中断时抛出
     */
    @Override
    public T take() throws InterruptedException {
        T item = target.take();
        dequeueCount++;
        return item;
    }

    /**
     * 在成功入队后记录采样到的队列大小，维护包装实例观察到的峰值。
     */
    private void updateMaxSize() {
        int currentSize = target.size();
        if (currentSize > maxSize) {
            maxSize = currentSize;
        }
    }

    /**
     * 读取底层队列当前包含的元素数。
     *
     * @return 当前元素数
     */
    @Override
    public int size() {
        return target.size();
    }

    /**
     * 检查底层队列是否无元素。
     *
     * @return 队列为空时返回 true
     */
    @Override
    public boolean isEmpty() {
        return target.isEmpty();
    }

    /**
     * 按底层队列的相等性规则查找元素。
     *
     * @param o 待查找元素，取值约束由底层队列决定
     * @return 找到元素时返回 true
     */
    @Override
    public boolean contains(Object o) {
        return target.contains(o);
    }

    /**
     * 取得底层队列当前元素的数组表示。
     *
     * @return 包含队列元素的数组
     */
    @Override
    public Object[] toArray() {
        return target.toArray();
    }

    /**
     * 按给定数组的元素类型取得底层队列的数组表示。
     *
     * @param a 非空参考数组，容量足够时允许底层队列复用
     * @param <T1> 结果数组的元素类型
     * @return 复用的数组或同类型的新数组
     */
    @Override
    public <T1> T1[] toArray(T1[] a) {
        return target.toArray(a);
    }

    /**
     * 按底层队列的规则移除一个匹配元素，此入口沿用原有的指标统计范围。
     *
     * @param o 待移除元素，取值约束由底层队列决定
     * @return 成功移除时返回 true
     */
    @Override
    public boolean remove(Object o) {
        return target.remove(o);
    }

    /**
     * 判断底层队列是否包含给定集合中的全部元素。
     *
     * @param c 非空待查找集合
     * @return 全部找到时返回 true
     */
    @Override
    public boolean containsAll(Collection<?> c) {
        return target.containsAll(c);
    }

    /**
     * 将一批元素交给底层队列添加，此入口沿用原有的指标统计范围。
     *
     * @param c 非空输入集合
     * @return 队列发生变化时返回 true
     */
    @Override
    public boolean addAll(Collection<? extends T> c) {
        return target.addAll(c);
    }

    /**
     * 从底层队列删除在指定集合中出现的元素。
     *
     * @param c 非空待删除元素集合
     * @return 队列发生变化时返回 true
     */
    @Override
    public boolean removeAll(Collection<?> c) {
        return target.removeAll(c);
    }

    /**
     * 让底层队列只保留指定集合中包含的元素。
     *
     * @param c 非空待保留元素集合
     * @return 队列发生变化时返回 true
     */
    @Override
    public boolean retainAll(Collection<?> c) {
        return target.retainAll(c);
    }

    /**
     * 清空底层队列，保留包装实例已有的累计指标。
     */
    @Override
    public void clear() {
        target.clear();
    }

    /**
     * 在指定时间内等待并移除队首元素，成功时记录出队。
     *
     * @param timeout 最长等待时间，单位由 unit 指定
     * @param unit    非空时间单位
     * @return 移除的元素，等待超时时返回 null
     * @throws InterruptedException 等待期间线程被中断时抛出
     */
    @Override
    public T poll(long timeout, TimeUnit unit) throws InterruptedException {
        T item = target.poll(timeout, unit);
        if (item != null) {
            dequeueCount++;
        }
        return item;
    }

    /**
     * 在指定时间内等待容量并插入元素，成功时记录入队和队列大小。
     *
     * @param t       待加入元素，取值约束由底层队列决定
     * @param timeout 最长等待时间，单位由 unit 指定
     * @param unit    非空时间单位
     * @return 成功入队时返回 true
     * @throws InterruptedException 等待期间线程被中断时抛出
     */
    @Override
    public boolean offer(T t, long timeout, TimeUnit unit) throws InterruptedException {
        boolean result = target.offer(t, timeout, unit);
        if (result) {
            enqueueCount++;
            updateMaxSize();
        }
        return result;
    }

    /**
     * 将底层队列当前可用的元素转移到目标集合。
     *
     * @param c 非空结果集合，底层队列会校验其是否可作为转移目标
     * @return 转移的元素数量
     */
    @Override
    public int drainTo(Collection<? super T> c) {
        return target.drainTo(c);
    }

    /**
     * 将底层队列当前可用的元素转移到目标集合，最多移动指定数量。
     *
     * @param c           非空结果集合，底层队列会校验其是否可作为转移目标
     * @param maxElements 最多要移动的元素数
     * @return 转移的元素数量
     */
    @Override
    public int drainTo(Collection<? super T> c, int maxElements) {
        return target.drainTo(c, maxElements);
    }

    /**
     * 将元素立即交给底层队列添加，此入口沿用原有的指标统计范围。
     *
     * @param t 待加入元素，取值约束由底层队列决定
     * @return 成功添加时返回 true
     */
    @Override
    public boolean add(T t) {
        return target.add(t);
    }

    /**
     * 读取底层队列当前可供使用的容量。
     *
     * @return 底层队列报告的剩余容量
     */
    @Override
    public int remainingCapacity() {
        return target.remainingCapacity();
    }

    /**
     * 立即移除队首元素，此入口沿用原有的指标统计范围。
     *
     * @return 移除的队首元素
     * @throws NoSuchElementException 队列为空时抛出
     */
    @Override
    public T remove() {
        return target.remove();
    }

    /**
     * 查看队首元素并保留队列内容。
     *
     * @return 当前队首元素
     * @throws NoSuchElementException 队列为空时抛出
     */
    @Override
    public T element() {
        return target.element();
    }

    /**
     * 查看队首元素并保留队列内容。
     *
     * @return 当前队首元素，队列为空时返回 null
     */
    @Override
    public T peek() {
        return target.peek();
    }

    /**
     * 返回底层队列的迭代器，保留底层队列的迭代和并发约束。
     *
     * @return 可遍历队列元素的迭代器
     */
    @Override
    public Iterator<T> iterator() {
        return target.iterator();
    }


    /**
     * 读取当前队列大小及包装器的累计指标，各指标独立读取。
     *
     * @return 当前观测值的快照
     */
    public QueueMetrics getMetrics() {
        return new QueueMetrics(
                target.size(),
                target.remainingCapacity(),
                enqueueCount,
                dequeueCount,
                maxSize
        );
    }

    /**
     * 保存一次阻塞队列观测结果，快照构造后各项数据保持固定。
     */
    public static class QueueMetrics {
        private final int currentSize;
        private final int remainingCapacity;
        private final long enqueueCount;
        private final long dequeueCount;
        private final long maxSize;

        /**
         * 使用已采样的队列指标创建快照。
         *
         * @param currentSize       当前元素数
         * @param remainingCapacity 当前剩余容量
         * @param enqueueCount      已统计的累计入队数
         * @param dequeueCount      已统计的累计出队数
         * @param maxSize           成功入队后观测到的最大元素数
         */
        public QueueMetrics(int currentSize, int remainingCapacity,
                            long enqueueCount, long dequeueCount, long maxSize) {
            this.currentSize = currentSize;
            this.remainingCapacity = remainingCapacity;
            this.enqueueCount = enqueueCount;
            this.dequeueCount = dequeueCount;
            this.maxSize = maxSize;
        }

        /**
         * 从已有快照复制指标，用于兼容子类构造其公开快照类型。
         *
         * @param metrics 非空原快照
         */
        protected QueueMetrics(QueueMetrics metrics) {
            this(metrics.currentSize, metrics.remainingCapacity,
                    metrics.enqueueCount, metrics.dequeueCount, metrics.maxSize);
        }

        /**
         * 按旧版顺序输出队列指标，供日志及诊断使用。
         *
         * @return 包含所有指标的文本
         */
        @Override
        public String toString() {
            return "QueueMetrics{" +
                    "currentSize=" + currentSize +
                    ", remainingCapacity=" + remainingCapacity +
                    ", enqueueCount=" + enqueueCount +
                    ", dequeueCount=" + dequeueCount +
                    ", maxSize=" + maxSize +
                    '}';
        }
    }
}
