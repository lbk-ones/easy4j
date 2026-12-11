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
 * 按名称前缀和序号创建平台线程。实例可在线程间共享，线程的启动和结束由执行器或调用方负责。
 */
public final class NamedThreadFactory implements ThreadFactory {
    private final ThreadFactory delegate;

    /**
     * 配置名称前缀和守护属性，沿用创建者的线程组。
     *
     * @param prefix 非空名称前缀
     * @param daemon 是否为守护线程
     */
    public NamedThreadFactory(String prefix, boolean daemon) {
        this(prefix, Thread.currentThread().getThreadGroup(), daemon, null);
    }

    /**
     * 配置平台线程的名称、线程组和未捕获异常处理器。
     *
     * @param prefix 非空名称前缀，后接工厂编号和线程序号
     * @param group 线程组，空值时按 JDK 默认行为选择
     * @param daemon 是否为守护线程
     * @param handler 非空时使用指定的未捕获异常处理器
     */
    public NamedThreadFactory(String prefix, ThreadGroup group, boolean daemon,
                              Thread.UncaughtExceptionHandler handler) {
        delegate = Easy4jThreads.platformThreadFactory(Objects.requireNonNull(prefix, "线程名前缀"),
                task -> Easy4jThreads.newPlatformThread(task, group, daemon, handler));
    }

    /**
     * 创建未启动的平台线程。
     *
     * @param task 非空任务
     * @return 由调用方或执行器启动的线程
     */
    @Override
    public Thread newThread(Runnable task) {
        return delegate.newThread(Objects.requireNonNull(task, "线程任务"));
    }
}
