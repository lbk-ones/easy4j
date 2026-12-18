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
package io.github.lbkones.rpc.utils;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import lombok.extern.slf4j.Slf4j;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理 ej-rpc 的 JVM 停机钩子，并复用各运行组件的正常关闭入口。
 */
@Slf4j
public final class RpcShutdown {
    /**
     * 保存仍需关闭的组件，按对象身份区分不同实例。
     */
    private static final Map<AutoCloseable, Phase> RESOURCES = new IdentityHashMap<>();

    /**
     * 标记本模块是否已注册 JVM 停机钩子。
     */
    private static boolean registered;

    /**
     * 停机开始后禁止登记新组件。
     */
    private static boolean shuttingDown;

    private RpcShutdown() {
    }

    /**
     * 容器先关闭，使其管理的服务在数据源仍可用时注销。
     */
    public enum Phase {
        CONTEXT,
        SERVER,
        CLIENT
    }

    /**
     * 为本 JVM 中的 RPC 组件注册一次停机回调。
     */
    public static synchronized void register() {
        if (shuttingDown) {
            throw new IllegalStateException("RPC is shutting down");
        }
        if (!registered) {
            Easy4jThreads.addShutdownHook(RpcShutdown::shutdown, "e4j-rpc-shutdown");
            registered = true;
        }
    }

    /**
     * 登记需要随 JVM 停机关闭的运行组件。
     */
    public static synchronized void track(AutoCloseable resource, Phase phase) {
        register();
        RESOURCES.put(resource, phase);
    }

    /**
     * 显式关闭完成后释放引用，允许同一 JVM 中反复启动 RPC。
     */
    public static synchronized void untrack(AutoCloseable resource) {
        RESOURCES.remove(resource);
    }

    /**
     * 按生命周期顺序关闭组件，最后关闭共享注册中心。
     */
    private static void shutdown() {
        List<AutoCloseable> resources;
        synchronized (RpcShutdown.class) {
            shuttingDown = true;
            resources = RESOURCES.entrySet().stream()
                    .sorted(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey)
                    .toList();
            RESOURCES.clear();
        }
        /*
         * 锁外执行关闭，允许正在关闭的组件撤销登记，最后由 RPC 集成层释放所属注册客户端。
         */
        resources.forEach(RpcShutdown::close);
        close(IntegratedFactory::closeRegistry);
    }

    /**
     * 单个组件关闭失败时继续清理其他组件。
     */
    private static void close(AutoCloseable resource) {
        try {
            resource.close();
        } catch (Exception e) {
            log.warn("Failed to close RPC resource during JVM shutdown", e);
        }
    }
}
