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

import java.lang.reflect.Method;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Easy4j 统一的线程与执行器工厂。创建时根据运行环境选择线程类型，
 * 执行器的关闭与任务回收由调用方负责，JVM 停机钩子则随进程管理。
 */
public final class Easy4jThreads {
    public static final String ENABLE_PROPERTY = "easy4j.virtual-threads.enable";

    private static final ThreadFactory VIRTUAL_THREADS = loadVirtualThreadFactory();
    private static final AtomicLong NAMED_FACTORY_NUMBER = new AtomicLong(1);

    private Easy4jThreads() {
    }

    public static boolean isNotSupportVirtual() {
        return VIRTUAL_THREADS == null || !Boolean.getBoolean(ENABLE_PROPERTY);
    }

    /**
     * 创建未启动的线程。虚拟线程关闭或不可用时按指定守护属性创建平台线程。
     *
     * @param task 启动后执行的任务
     * @param name 线程名
     * @param daemon 采用平台线程时的守护属性
     * @return 由调用方启动的线程
     */
    public static Thread newThread(Runnable task, String name, boolean daemon) {
        return newThread(task, name, () -> newPlatformThread(task, name, daemon));
    }

    public static Thread newThread(Runnable task, String name, Supplier<Thread> platformThread) {
        if (isNotSupportVirtual()) {
            return platformThread.get();
        }
        Thread thread = VIRTUAL_THREADS.newThread(task);
        thread.setName(name);
        return thread;
    }

    public static Thread startThread(Runnable task, String name, boolean daemon) {
        Thread thread = newThread(task, name, daemon);
        thread.start();
        return thread;
    }

    /**
     * 将资源关闭任务注册为 JVM 停机钩子，由 JVM 在退出时启动。
     *
     * @param task JVM 退出时需要执行的资源释放任务
     * @param name 钩子线程名
     */
    public static void addShutdownHook(Runnable task, String name) {
        /*
         * 停机钩子在 JVM 关闭过程中运行，使用独立平台线程执行完整的资源释放流程。
         */
        Runtime.getRuntime().addShutdownHook(newPlatformThread(task, name, false));
    }

    /**
     * 创建尚未启动的平台线程，供虚拟线程不可用的场景和 JVM 停机过程使用。
     *
     * @param task 启动后执行的任务
     * @param name 线程名
     * @param daemon 是否作为守护线程运行
     * @return 未启动的平台线程
     */
    private static Thread newPlatformThread(Runnable task, String name, boolean daemon) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(daemon);
        return thread;
    }

    /**
     * 为命名工厂创建带显式线程组的平台线程。
     *
     * @param task 非空线程任务
     * @param group 线程组，可为空
     * @param daemon 是否为守护线程
     * @return 由线程工厂命名的未启动平台线程
     */
    static Thread newPlatformThread(Runnable task, ThreadGroup group, boolean daemon) {
        Thread thread = new Thread(group, task);
        thread.setDaemon(daemon);
        thread.setPriority(Thread.NORM_PRIORITY);
        return thread;
    }

    public static ThreadFactory threadFactory(String prefix, ThreadFactory platformFactory) {
        if (isNotSupportVirtual()) {
            return platformFactory;
        }
        AtomicLong number = new AtomicLong(1);
        return task -> {
            Thread thread = VIRTUAL_THREADS.newThread(task);
            thread.setName(prefix + number.getAndIncrement());
            return thread;
        };
    }

    /**
     * 提供统一命名的线程工厂，按配置切换虚拟线程与平台线程。
     *
     * @param prefix 线程名前缀
     * @param daemon 使用平台线程时的守护属性
     * @return 可交给线程池或框架组件的线程工厂
     */
    public static ThreadFactory threadFactory(String prefix, boolean daemon) {
        AtomicLong number = new AtomicLong(1);
        ThreadFactory platformFactory = Executors.defaultThreadFactory();
        return threadFactory(prefix, task -> {
            Thread thread = platformFactory.newThread(task);
            thread.setName(prefix + number.getAndIncrement());
            thread.setDaemon(daemon);
            return thread;
        });
    }

    /**
     * 包装必须使用平台线程的组件工厂，保留其线程类型、优先级及守护属性，只统一线程命名。
     *
     * @param prefix 线程名前缀，后接线程池编号与池内序号
     * @param factory 组件提供的底层平台线程工厂
     * @return 始终创建平台线程的命名工厂
     */
    public static ThreadFactory platformThreadFactory(String prefix, ThreadFactory factory) {
        return namedThreadFactory(prefix, factory, true);
    }

    /**
     * 在创建工厂时选择线程类型，并为两种类型沿用相同的工厂编号和池内编号规则。
     *
     * @param prefix 线程名前缀，后接工厂编号与池内序号
     * @param platformFactory 创建平台线程的底层工厂
     * @param platformOnly 为 true 时固定使用平台线程，否则按当前 JVM 配置选择
     * @return 创建未启动线程的工厂
     */
    static ThreadFactory namedThreadFactory(String prefix, ThreadFactory platformFactory, boolean platformOnly) {
        ThreadFactory factory = platformOnly || isNotSupportVirtual() ? platformFactory : VIRTUAL_THREADS;
        String poolPrefix = prefix + NAMED_FACTORY_NUMBER.getAndIncrement() + "-";
        AtomicLong number = new AtomicLong(1);
        return task -> {
            Thread thread = factory.newThread(task);
            thread.setName(poolPrefix + number.getAndIncrement());
            return thread;
        };
    }

    public static ExecutorService newFixedThreadPool(int size, String prefix) {
        return Executors.newFixedThreadPool(size, threadFactory(prefix, Executors.defaultThreadFactory()));
    }

    public static ExecutorService newCachedThreadPool(String prefix) {
        return Executors.newCachedThreadPool(threadFactory(prefix, Executors.defaultThreadFactory()));
    }

    public static ExecutorService newSingleThreadExecutor(String prefix, ThreadFactory platformFactory) {
        return Executors.newSingleThreadExecutor(threadFactory(prefix, platformFactory));
    }

    public static ScheduledExecutorService newSingleThreadScheduledExecutor(String prefix, ThreadFactory platformFactory) {
        return Executors.newSingleThreadScheduledExecutor(threadFactory(prefix, platformFactory));
    }

    /**
     * 创建按顺序执行任务的单线程执行器，调用方负责关闭。
     *
     * @param prefix 线程名前缀
     * @param daemon 使用平台线程时是否为守护线程
     * @return 支持虚拟线程配置的执行器
     */
    public static ExecutorService newSingleThreadExecutor(String prefix, boolean daemon) {
        return Executors.newSingleThreadExecutor(threadFactory(prefix, daemon));
    }

    /**
     * 创建只使用一个工作线程的定时执行器，周期任务之间不会并发执行。
     *
     * @param prefix 线程名前缀
     * @param daemon 使用平台线程时是否为守护线程
     * @return 由调用方关闭的定时执行器
     */
    public static ScheduledExecutorService newSingleThreadScheduledExecutor(String prefix, boolean daemon) {
        return Executors.newSingleThreadScheduledExecutor(threadFactory(prefix, daemon));
    }

    public static ThreadPoolExecutor newThreadPool(int coreSize, int maxSize, long keepAlive, TimeUnit unit,
                                                   BlockingQueue<Runnable> queue, ThreadFactory factory,
                                                   RejectedExecutionHandler rejectionHandler) {
        return new ThreadPoolExecutor(coreSize, maxSize, keepAlive, unit, queue, factory, rejectionHandler);
    }

    private static ThreadFactory loadVirtualThreadFactory() {
        try {
            Method ofVirtual = Thread.class.getMethod("ofVirtual");
            // Invoke the public builder interface so no access to JDK internals is needed.
            Method factory = ofVirtual.getReturnType().getMethod("factory");
            return (ThreadFactory) factory.invoke(ofVirtual.invoke(null));
        } catch (NoSuchMethodException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to initialize the virtual thread factory", e);
        }
    }
}
