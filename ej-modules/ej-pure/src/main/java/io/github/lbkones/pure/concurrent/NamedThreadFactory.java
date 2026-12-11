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

import java.util.Objects;
import java.util.concurrent.ThreadFactory;

/**
 * 按名称前缀和序号创建线程，构造时由 Easy4jThreads 根据 JVM 配置选择虚拟线程或平台线程。
 * 需要保留平台属性的组件可使用 platform 工厂。实例可在线程间共享，线程的启动和结束由执行器或调用方负责。
 */
public final class NamedThreadFactory implements ThreadFactory {
    private final ThreadFactory delegate;
    private final Thread.UncaughtExceptionHandler handler;

    /**
     * 创建遵循虚拟线程开关的命名工厂。创建平台线程时沿用创建者的线程组。
     *
     * @param prefix 非空名称前缀
     * @param daemon 平台线程的守护属性，虚拟线程始终是守护线程
     */
    public NamedThreadFactory(String prefix, boolean daemon) {
        this(prefix, Thread.currentThread().getThreadGroup(), daemon, null);
    }

    /**
     * 创建遵循虚拟线程开关的命名工厂，并为线程设置可选的未捕获异常处理器。
     *
     * @param prefix 非空名称前缀，后接工厂编号和线程序号
     * @param group 平台线程的线程组，空值时按 JDK 默认行为选择，虚拟线程使用 JDK 的专用线程组
     * @param daemon 平台线程的守护属性，虚拟线程始终是守护线程
     * @param handler 非空时使用指定的未捕获异常处理器
     */
    public NamedThreadFactory(String prefix, ThreadGroup group, boolean daemon,
                              Thread.UncaughtExceptionHandler handler) {
        this(prefix, group, daemon, handler, false);
    }

    /**
     * 创建固定使用平台线程的命名工厂，供要求平台线程属性的组件使用。
     *
     * @param prefix 非空名称前缀，后接工厂编号和线程序号
     * @param group 平台线程的线程组，空值时按 JDK 默认行为选择
     * @param daemon 是否将平台线程设为守护线程
     * @param handler 非空时使用指定的未捕获异常处理器
     * @return 始终创建平台线程的命名工厂
     */
    public static NamedThreadFactory platform(String prefix, ThreadGroup group, boolean daemon,
                                              Thread.UncaughtExceptionHandler handler) {
        return new NamedThreadFactory(prefix, group, daemon, handler, true);
    }

    /**
     * 保存命名工厂确定的线程类型和异常处理器，线程一律由调用方启动。
     *
     * @param prefix 非空名称前缀
     * @param group 平台线程的线程组，空值时按 JDK 默认行为选择
     * @param daemon 平台线程的守护属性
     * @param handler 非空时使用指定的未捕获异常处理器
     * @param platformOnly 为 true 时固定使用平台线程，否则遵循虚拟线程开关
     */
    private NamedThreadFactory(String prefix, ThreadGroup group, boolean daemon,
                               Thread.UncaughtExceptionHandler handler, boolean platformOnly) {
        delegate = Easy4jThreads.namedThreadFactory(
                Objects.requireNonNull(prefix, "线程名前缀"),
                task -> Easy4jThreads.newPlatformThread(task, group, daemon),
                platformOnly
        );
        this.handler = handler;
    }

    /**
     * 创建未启动的线程，并在配置了异常处理器时应用到该线程。
     *
     * @param task 非空任务
     * @return 由调用方或执行器启动的线程
     */
    @Override
    public Thread newThread(Runnable task) {
        Thread thread = delegate.newThread(Objects.requireNonNull(task, "线程任务"));
        if (handler != null) {
            thread.setUncaughtExceptionHandler(handler);
        }
        return thread;
    }
}
