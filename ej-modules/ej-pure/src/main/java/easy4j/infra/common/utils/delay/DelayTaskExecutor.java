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
package easy4j.infra.common.utils.delay;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.TaskRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 保存延时任务的数据、到期时间与回调，供延时队列按到期时间排序。
 * 创建后各字段固定，回调的执行线程由任务执行器决定。
 *
 * @param <T> 任务数据类型
 */
class DelayTask<T> implements Delayed {
    /**
     * 业务数据
     */
    private final T data;
    /**
     * 执行时间戳 毫秒
     */
    private final long executeTime;
    /**
     * 任务执行器
     */
    private final TaskRunner<T> taskRunner;

    /**
     * 记录任务数据和回调，并从当前时间计算任务到期时间。
     *
     * @param data       任务数据，可为空
     * @param delayMs    等待时长，单位为毫秒
     * @param taskRunner 执行回调，可为空，为空时到期任务跳过执行
     */
    public DelayTask(T data, long delayMs, TaskRunner<T> taskRunner) {
        this.data = data;
        this.executeTime = System.currentTimeMillis() + delayMs;
        this.taskRunner = taskRunner;
    }

    /**
     * 取得任务携带的业务数据。
     *
     * @return 提交时的数据，可为空
     */
    public T getData() {
        return data;
    }

    /**
     * 用提交时的数据调用任务回调。没有配置回调时直接结束。
     */
    public void run() {
        if (taskRunner != null) {
            taskRunner.run(getData());
        }
    }

    /**
     * 取得距离任务到期的时间。
     *
     * @param unit 非空时间单位
     * @return 以指定单位表示的剩余时间，到期后小于或等于零
     */
    @Override
    public long getDelay(TimeUnit unit) {
        long remain = executeTime - System.currentTimeMillis();
        return unit.convert(remain, TimeUnit.MILLISECONDS);
    }

    /**
     * 比较两个任务的剩余时间，供队列优先取出先到期的任务。
     *
     * @param o 非空待比较的延时元素
     * @return 本任务更早、同时或更迟到期时分别返回负数、零或正数
     */
    @Override
    public int compareTo(Delayed o) {
        return Long.compare(this.getDelay(TimeUnit.MILLISECONDS), o.getDelay(TimeUnit.MILLISECONDS));
    }
}

/**
 * 由单个后台线程读取到期任务，再由有界工作线程池执行回调。
 * 调用方负责在结束使用时调用 shutdown，停止队列消费及工作线程。
 */
public class DelayTaskExecutor {
    private static final Logger LOGGER = LoggerFactory.getLogger(DelayTaskExecutor.class);
    private static final String POOL_NAME = "delay-task-runner-pool";

    private final DelayQueue<DelayTask<?>> delayQueue = new DelayQueue<>();
    private final Thread workerThread;
    private volatile boolean running = true;
    private final ThreadPoolExecutor taskExecutor;

    /**
     * 启动延时队列消费线程，工作线程池沿用原有容量和饱和处理策略。
     */
    public DelayTaskExecutor() {
        LOGGER.info("初始化名称为：{}的线程池", POOL_NAME);
        taskExecutor = Easy4jThreads.newThreadPool(
                8,
                16,
                10,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(500),
                Easy4jThreads.threadFactory("Thread-" + POOL_NAME + "-", false),
                new ThreadPoolExecutor.CallerRunsPolicy());
        workerThread = Easy4jThreads.startThread(this::loopRun, "delay-task-worker", true);
    }

    /**
     * 将任务安排在给定延时后执行，延时小于等于零时在调用线程直接执行。
     *
     * @param data       任务数据，可为空
     * @param delayMs    等待时长，单位为毫秒
     * @param taskRunner 执行回调，立即执行时不能为空
     * @param <T>        任务数据类型
     */
    public <T> void submit(T data, long delayMs, TaskRunner<T> taskRunner) {
        if (delayMs <= 0) {
            taskRunner.run(data);
            return;
        }
        delayQueue.put(new DelayTask<>(data, delayMs, taskRunner));
    }

    /**
     * 循环读取到期任务并提交线程池。线程池饱和时，消费线程代为执行任务。
     */
    private void loopRun() {
        while (running) {
            try {
                DelayTask<?> task = delayQueue.take();
                taskExecutor.submit(task::run);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                /*
                 * 单个任务提交失败时保留异常现场，随后继续处理队列。
                 */
                LOGGER.error("提交延时任务失败", e);
            }
        }
    }

    /**
     * 停止消费线程，尝试中断正在执行的任务，并取消已提交但尚未执行的任务。
     */
    public void shutdown() {
        running = false;
        workerThread.interrupt();
        for (Runnable pending : taskExecutor.shutdownNow()) {
            if (pending instanceof Future<?> future) {
                future.cancel(true);
            }
        }
    }
}
