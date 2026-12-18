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
package io.github.lbkones.rpc.retry;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.exception.RpcException;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.sql.SQLException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 基于LinkedBlockingQueue的消费并重推（指数退避）处理器
 *
 * @param <T> 队列元素类型
 * @author bokun
 * @since 2.0.1
 */
@Slf4j
public class RetryableQueueConsumer<T> {
    // 核心阻塞队列
    private final LinkedBlockingQueue<RetryableElement<T>> queue;
    // 消费线程池
    private final ExecutorService consumerExecutor;

    // 初始退避时间（毫秒）
    private final long initialBackoffMs;
    // 最大退避时间（避免无限增长）
    private final long maxBackoffMs;
    // 消费线程数
    private final int consumerThreadNum;
    // 优雅停机标识
    private volatile boolean isShutdown = false;

    /**
     * 可重试的队列元素包装类
     * 包含原始数据+已重试次数
     */
    public static class RetryableElement<T> {
        // 原始业务数据
        @Getter
        private final T data;
        // 已重试次数（原子类型保证并发安全）
        private final AtomicInteger retryCount;

        @Getter
        // 最大重试次数（超过则放弃）
        private final int maxRetryCount;

        public RetryableElement(T data, int maxRetryCount) {
            this.data = data;
            this.retryCount = new AtomicInteger(0);
            this.maxRetryCount = maxRetryCount;
        }

        public int getRetryCount() {
            return retryCount.get();
        }

        public void incrementRetryCount() {
            retryCount.incrementAndGet();
        }
    }

    /**
     * 构造函数
     *
     * @param initialBackoffMs  初始退避时间（ms）
     * @param maxBackoffMs      最大退避时间（ms）
     * @param consumerThreadNum 消费线程数
     * @param queueCapacity     队列容量
     * @param threadPrefix      线程前缀
     */
    public RetryableQueueConsumer(long initialBackoffMs, long maxBackoffMs,
                                  int consumerThreadNum, int queueCapacity, String threadPrefix) {
        this.initialBackoffMs = initialBackoffMs;
        this.maxBackoffMs = maxBackoffMs;
        this.consumerThreadNum = consumerThreadNum;
        this.queue = new LinkedBlockingQueue<>(queueCapacity);

        // 初始化消费线程池（核心线程数=消费线程数，避免频繁创建销毁）
        this.consumerExecutor = Easy4jThreads.newThreadPool(
                consumerThreadNum,
                consumerThreadNum,
                0L,
                TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(),
                Easy4jThreads.threadFactory(StrUtil.blankToDefault(threadPrefix, "") + "queue-consumer-", false),
                new ThreadPoolExecutor.DiscardPolicy() // 拒绝策略（可根据业务调整）
        );
    }

    /**
     * 添加元素到队列
     *
     * @param data 原始业务数据
     * @throws InterruptedException 中断异常
     */
    public void add(T data, int retryCount) throws InterruptedException {
        if (isShutdown) {
            throw new IllegalStateException("The queue processor has been shut down and cannot accept elements");
        }
        if (retryCount > 0) {
            queue.put(new RetryableElement<>(data, retryCount));
        }
    }

    /**
     * 启动消费,每个元素都有自己的重试次数和退避指数
     *
     * @param handler 业务处理逻辑（抛出异常则视为处理失败）
     */
    public void startConsume(ConsumerHandler<T> handler) {
        for (int i = 0; i < consumerThreadNum; i++) {
            consumerExecutor.submit(() -> {
                while (!isShutdown && !Thread.currentThread().isInterrupted()) {
                    try {
                        RetryableElement<T> element = queue.take();
                        try {
                            handler.handle(element.getData());
                        } catch (Throwable e) {
                            String errorMsg = determineException(e);
                            if (errorMsg == null) {
                                continue;
                            }
                            int currentRetry = element.getRetryCount();
                            int maxRetryTimes = element.getMaxRetryCount();

                            if (currentRetry >= maxRetryTimes) {
                                log.error("The retry count for element [{}] has reached the maximum limit [{}]. Processing is abandoned. Exception: {}",
                                        element.getData(), maxRetryTimes, errorMsg);
                                continue;
                            }

                            // 计算指数退避时间：initialBackoffMs * (2^currentRetry)
                            long backoffMs = initialBackoffMs * (1L << currentRetry);
                            backoffMs = Math.min(backoffMs, maxBackoffMs);
                            TimeUnit.MILLISECONDS.sleep(backoffMs);
                            element.incrementRetryCount();
                            queue.put(element);
                            log.info("Element [{}] processing failed, retry [{}] times, backoff [{}] ms and retry, exception:{}",
                                    element.getData().getClass().getSimpleName(), currentRetry, backoffMs, errorMsg);
                        }
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    } catch (Exception ex) {
                        log.error("Abnormal consumption thread:" + ex.getMessage());
                    }
                }
            });
        }
    }

    /**
     * 决定是否要重试，如果返回的字符串不为null那么就代表需要重试
     *
     * @param e 要决断的异常
     * @return String
     */
    public static String determineException(Throwable e) {
        boolean flag = false;
        Throwable cause = e.getCause();
        if (e instanceof RpcException ) {
            RpcException rpcException = (RpcException)e;
            return rpcException.isWillRetry() ? "throw exception to retry" : null;
        }
        if (
                e instanceof TimeoutException ||
                        e instanceof RejectedExecutionException ||
                        e instanceof SQLException ||
                        e instanceof IOException
        ) {
            flag = true;
        } else {
            if (cause != null) {
                return determineException(cause);
            }
        }
        return flag ? e.getClass().getName() : null;
    }

    /**
     * 优雅关闭队列处理器
     *
     * @param timeout 关闭超时时间
     * @param unit    时间单位
     * @throws InterruptedException 中断异常
     */
    public void shutdown(long timeout, TimeUnit unit) throws InterruptedException {
        isShutdown = true;
        // 关闭线程池，不再接受新任务
        consumerExecutor.shutdown();
        // 等待线程池处理完现有任务
        if (!consumerExecutor.awaitTermination(timeout, unit)) {
            // 超时后强制关闭
            consumerExecutor.shutdownNow();
        }
        queue.clear();
        log.info("The queue processor【{}】 has gracefully shut down", Thread.currentThread().getName());
    }

    /**
     * 优雅关闭队列处理器
     *
     * @throws InterruptedException 中断异常
     */
    public void shutdownNow() throws InterruptedException {
        isShutdown = true;
        // 关闭线程池，不再接受新任务
        consumerExecutor.shutdownNow();
        queue.clear();
        log.info("The queue processor【{}】 has gracefully shut down", Thread.currentThread().getName());
    }


    /**
     * 在独立进程中演示重试退避，示例参数仅用于观察消费行为，不影响生产调用。
     *
     * @param args 命令行参数，本示例不读取
     * @throws InterruptedException 等待演示结束或关闭队列时线程被中断
     */
    public static void main(String[] args) throws InterruptedException {
        final long initialDelayMillis = TimeUnit.SECONDS.toMillis(1);
        final long maxDelayMillis = TimeUnit.MINUTES.toMillis(1);
        final int consumerThreads = 1;
        final int queueCapacity = 100;
        final int sampleCount = 5;
        final int maxRetries = 3;
        final double successProbability = 0.1;
        final int runMinutes = 10;
        final int shutdownSeconds = 5;
        RetryableQueueConsumer<String> consumer = new RetryableQueueConsumer<>(
                initialDelayMillis, maxDelayMillis, consumerThreads, queueCapacity, "test-");
        try {
            for (int i = 0; i < sampleCount; i++) {
                consumer.add("测试数据-" + i, maxRetries);
            }
            consumer.startConsume(data -> {
                if (Math.random() > successProbability) {
                    throw new RuntimeException("业务处理失败（模拟）");
                }
                System.out.println("成功处理元素：" + data + "，线程：" + Thread.currentThread().getName());
            });
            TimeUnit.MINUTES.sleep(runMinutes);
        } finally {
            consumer.shutdown(shutdownSeconds, TimeUnit.SECONDS);
        }
    }
}
