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
package io.github.lbkones.schedule;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.text.SP;
import org.quartz.SchedulerConfigException;
import org.quartz.simpl.SimpleThreadPool;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 使用 Easy4jThreads 创建 Quartz 任务工作线程，继承 SimpleThreadPool 的配置属性。
 * 工作线程使用平台线程，保留守护属性、优先级和线程组。每个调度器独享一个池，
 * Quartz 负责调用初始化与关闭入口，任务完成时归还可用容量。
 */
public final class Easy4jScheduleThreadPool extends SimpleThreadPool {
    private static final String MAIN_THREAD_GROUP = "main";
    private static final String GROUP_SUFFIX = "-SimpleThreadPool";
    private static final String WORKER_SUFFIX = "_Worker";

    private final ReentrantLock lifecycle = new ReentrantLock();
    private final Condition capacityAvailable = lifecycle.newCondition();
    private String schedulerName;
    private ThreadPoolExecutor workers;
    private int available;
    private boolean stopped;

    /**
     * 保存调度器名称，在 Quartz 未显式指定线程名称前缀时用于命名工作线程。
     *
     * @param schedName 初始化前由 Quartz 提供的调度器名称
     */
    @Override
    public void setInstanceName(String schedName) {
        schedulerName = schedName;
    }

    /**
     * 校验 Quartz 的线程配置并启动固定数量的工作线程。初始化失败时关闭已创建的线程。
     *
     * @throws SchedulerConfigException 线程数小于 1 或优先级超出平台线程允许范围
     */
    @Override
    public void initialize() throws SchedulerConfigException {
        lifecycle.lock();
        try {
            if (workers != null || stopped) {
                return;
            }
            int size = getThreadCount();
            int priority = getThreadPriority();
            if (size < 1) {
                throw new SchedulerConfigException("Quartz 工作线程数必须大于 0");
            }
            if (priority < Thread.MIN_PRIORITY || priority > Thread.MAX_PRIORITY) {
                throw new SchedulerConfigException("Quartz 工作线程优先级必须在 " + Thread.MIN_PRIORITY
                        + " 到 " + Thread.MAX_PRIORITY + " 之间");
            }

            Thread initializer = Thread.currentThread();
            ThreadGroup group = initializer.getThreadGroup();
            if (!isThreadsInheritGroupOfInitializingThread()) {
                while (group.getParent() != null && !MAIN_THREAD_GROUP.equals(group.getName())) {
                    group = group.getParent();
                }
                group = new ThreadGroup(group, schedulerName + GROUP_SUFFIX);
            }
            String prefix = getThreadNamePrefix() == null ? schedulerName + WORKER_SUFFIX : getThreadNamePrefix();
            var factory = NamedThreadFactory.platform(prefix + SP.DASH, group, isMakeThreadsDaemons(), null);
            boolean inheritLoader = isThreadsInheritContextClassLoaderOfInitializingThread();
            ClassLoader loader = initializer.getContextClassLoader();
            ThreadPoolExecutor executor = Easy4jThreads.newThreadPool(
                    size, size, 0, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(size),
                    task -> {
                        Thread thread = factory.newThread(task);
                        thread.setPriority(priority);
                        if (inheritLoader) {
                            thread.setContextClassLoader(loader);
                        }
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy()
            );
            try {
                executor.prestartAllCoreThreads();
            } catch (RuntimeException | Error e) {
                executor.shutdown();
                throw e;
            }
            workers = executor;
            available = size;
        } finally {
            lifecycle.unlock();
        }
    }

    /**
     * 等待任务池出现可用容量。Quartz 据此获取触发器，所有线程忙碌时先等待任务完成。
     *
     * @return 当前可接收的任务数，尚未初始化或已经关闭时返回 0
     */
    @Override
    public int blockForAvailableThreads() {
        lifecycle.lock();
        try {
            while (workers != null && !stopped && available == 0) {
                capacityAvailable.awaitUninterruptibly();
            }
            return stopped ? 0 : available;
        } finally {
            lifecycle.unlock();
        }
    }

    /**
     * 为 Quartz 已取得的触发器预留一个工作线程容量并提交任务。
     * 容量由正在执行及已提交的任务共同占用，避免调度器提前取得更多触发器。
     *
     * @param runnable Quartz 提交的任务，空值直接拒绝
     * @return 是否已接收任务，池未初始化、已关闭或容量用尽时返回 false
     */
    @Override
    public boolean runInThread(Runnable runnable) {
        lifecycle.lock();
        try {
            if (runnable == null || workers == null || stopped || available == 0) {
                return false;
            }
            available--;
            try {
                workers.execute(() -> executeTask(runnable));
            } catch (RuntimeException | Error e) {
                available++;
                capacityAvailable.signalAll();
                throw e;
            }
            return true;
        } finally {
            lifecycle.unlock();
        }
    }

    /**
     * 执行任务，并在运行结束或失败时归还容量以唤醒调度器。
     *
     * @param runnable 已接收的非空 Quartz 任务
     */
    private void executeTask(Runnable runnable) {
        try {
            runnable.run();
        } catch (Throwable e) {
            getLog().error("Quartz 工作线程执行任务失败", e);
        } finally {
            lifecycle.lock();
            try {
                available++;
                capacityAvailable.signalAll();
            } finally {
                lifecycle.unlock();
            }
        }
    }

    /**
     * 停止接收新任务并唤醒等待容量的调度线程，保留已提交任务的执行。
     *
     * @param waitForJobsToComplete 为 true 时等待线程池完全终止，为 false 时立即返回
     */
    @Override
    public void shutdown(boolean waitForJobsToComplete) {
        ThreadPoolExecutor executor;
        lifecycle.lock();
        try {
            stopped = true;
            executor = workers;
            if (executor != null) {
                executor.shutdown();
            }
            capacityAvailable.signalAll();
        } finally {
            lifecycle.unlock();
        }

        if (executor != null && waitForJobsToComplete) {
            boolean interrupted = false;
            try {
                while (!executor.isTerminated()) {
                    try {
                        executor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
