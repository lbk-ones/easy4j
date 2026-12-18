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
package io.github.lbkones.rpc.server;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.netty.util.concurrent.DefaultThreadFactory;

public class DefaultThreadFactory2 extends DefaultThreadFactory {
    Thread.UncaughtExceptionHandler uncaughtExceptionHandler;

    public DefaultThreadFactory2(Class<?> poolType) {
        super(poolType);
    }

    public DefaultThreadFactory2(String poolName) {
        super(poolName);
    }

    public DefaultThreadFactory2(Class<?> poolType, boolean daemon) {
        super(poolType, daemon);
    }

    public DefaultThreadFactory2(String poolName, boolean daemon) {
        super(poolName, daemon);
    }

    public DefaultThreadFactory2(Class<?> poolType, int priority) {
        super(poolType, priority);
    }

    public DefaultThreadFactory2(String poolName, int priority) {
        super(poolName, priority);
    }

    public DefaultThreadFactory2(Class<?> poolType, boolean daemon, int priority) {
        super(poolType, daemon, priority);
    }

    public DefaultThreadFactory2(String poolName, boolean daemon, int priority, ThreadGroup threadGroup) {
        super(poolName, daemon, priority, threadGroup);
    }

    public DefaultThreadFactory2(String poolName, boolean daemon, int priority, ThreadGroup threadGroup, Thread.UncaughtExceptionHandler uncaughtExceptionHandler) {
        super(poolName, daemon, priority, threadGroup);
        this.uncaughtExceptionHandler = uncaughtExceptionHandler;
    }

    public DefaultThreadFactory2(String poolName, boolean daemon, int priority) {
        super(poolName, daemon, priority);
    }

    @Override
    protected Thread newThread(Runnable r, String name) {
        Thread thread = Easy4jThreads.newThread(r, name, () -> super.newThread(r, name));
        if (this.uncaughtExceptionHandler != null) {
            thread.setUncaughtExceptionHandler(this.uncaughtExceptionHandler);
        }
        return thread;
    }
}
