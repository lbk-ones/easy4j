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
package easy4j.infra.rpc.registry;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import easy4j.infra.rpc.exception.RegistryException;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 通过定时读取和比较快照实现 JDBC 注册中心的订阅。
 * 每个订阅保留上一次快照。轮询比较键及其值，生成新增、更新或删除事件；观察到的首批数据也会产生新增事件。
 */
@Slf4j
public abstract class PollingRegistry implements Registry {
    private final long periodMillis;
    private final Map<String, Subscription> subscriptions = new ConcurrentHashMap<>();
    private final Collection<ConnectionListener> connectionListeners = new CopyOnWriteArrayList<>();
    private ScheduledExecutorService executor;
    private ConnectionState state;

    protected PollingRegistry(long periodMillis) {
        if (periodMillis <= 0) {
            throw new IllegalArgumentException("Registry check period must be positive");
        }
        this.periodMillis = periodMillis;
    }

    @Override
    public synchronized void start() {
        if (executor == null) {
            executor = Easy4jThreads.newSingleThreadScheduledExecutor(
                    "e4j-rpc-registry-",
                    new NamedThreadFactory("e4j-rpc-registry-", true)
            );
            executor.scheduleWithFixedDelay(this::poll, 0, periodMillis, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void connectUntilTimeout(Duration timeout) {
        long start = System.nanoTime();
        long nanos = timeout.isNegative() || timeout.isZero() ? Long.MAX_VALUE : timeout.toNanos();
        while (!isConnected()) {
            long remaining = nanos - (System.nanoTime() - start);
            if (remaining <= 0) {
                throw new RegistryException("RPC registry connection timed out after " + timeout);
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RegistryException("Interrupted while waiting for the RPC registry", e);
            }
        }
    }

    @Override
    public void addConnectionStateListener(ConnectionListener listener) {
        connectionListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public void subscribe(String path, SubscribeListener listener) {
        Objects.requireNonNull(listener, "listener");
        subscriptions.compute(normalize(path), (key, existing) -> {
            Subscription subscription = existing == null ? new Subscription() : existing;
            subscription.listeners.addIfAbsent(listener);
            return subscription;
        });
    }

    /**
     * 添加整表快照监听器，同一监听实例只加入一次。
     */
    @Override
    public void subscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        subscriptions.computeIfAbsent(normalize(path), ignored -> new Subscription())
                .snapshots.addIfAbsent(Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public boolean isSubscribe(String path) {
        return subscriptions.containsKey(normalize(path));
    }

    @Override
    public void unsubscribe(String path) {
        subscriptions.remove(normalize(path));
    }

    /**
     * 只移除指定监听器，保留同路径的其他订阅。
     */
    @Override
    public void unsubscribe(String path, SubscribeListener listener) {
        subscriptions.computeIfPresent(normalize(path), (key, subscription) -> {
            subscription.listeners.remove(listener);
            return subscription.listeners.isEmpty() && subscription.snapshots.isEmpty() ? null : subscription;
        });
    }

    /**
     * 移除快照监听器，保留仍有其他观察者的轮询订阅。
     */
    @Override
    public void unsubscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        subscriptions.computeIfPresent(normalize(path), (key, subscription) -> {
            subscription.snapshots.remove(listener);
            return subscription.listeners.isEmpty() && subscription.snapshots.isEmpty() ? null : subscription;
        });
    }

    /**
     * 读取路径的当前键值快照。
     */
    protected abstract Map<String, String> snapshot(String path);

    /**
     * 多服务快照读取入口，后端可以合并成批量查询。
     */
    protected Map<String, Map<String, String>> snapshots(Collection<String> paths) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        paths.forEach(path -> result.put(path, snapshot(path)));
        return result;
    }

    @Override
    public Map<String, String> entries(String path) {
        String prefix = prefix(normalize(path));
        Map<String, String> values = snapshot(normalize(path));
        values.keySet().removeIf(key -> !key.startsWith(prefix)
                || key.length() == prefix.length() || key.indexOf('/', prefix.length()) >= 0);
        return values;
    }

    @Override
    public Collection<String> children(String path) {
        String prefix = prefix(normalize(path));
        Collection<String> children = new LinkedHashSet<>();
        for (String key : snapshot(normalize(path)).keySet()) {
            if (key.startsWith(prefix) && key.length() > prefix.length()) {
                String remainder = key.substring(prefix.length());
                int slash = remainder.indexOf('/');
                children.add(slash < 0 ? remainder : remainder.substring(0, slash));
            }
        }
        return children;
    }

    protected static String normalize(String path) {
        Objects.requireNonNull(path, "path");
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    protected static String prefix(String path) {
        return path.endsWith("/") ? path : path + "/";
    }

    /**
     * 检查连接状态后比较各订阅的快照。单个监听器抛出的运行时异常由回调入口记录，其他监听器仍可收到通知。
     */
    private synchronized void poll() {
        if (executor == null) {
            return;
        }
        try {
            if (!isConnected()) {
                updateConnectionState(false);
                return;
            }
            updateConnectionState(true);
            snapshots(Set.copyOf(subscriptions.keySet())).forEach((path, current) -> {
                Subscription subscription = subscriptions.get(path);
                if (subscription == null) {
                    return;
                }
                Map<String, String> previous = subscription.values;
                subscription.values = current;
                if (!previous.equals(current)) {
                    RegistrySnapshot immutable = new RegistrySnapshot(Map.copyOf(current), RegistrySnapshot.Source.POLL);
                    subscription.snapshots.forEach(listener -> callListener(listener, immutable));
                }
                previous.forEach((key, value) -> {
                    if (!current.containsKey(key)) {
                        notify(subscription, path, key, value, Event.Type.REMOVE);
                    }
                });
                current.forEach((key, value) -> {
                    if (!previous.containsKey(key)) {
                        notify(subscription, path, key, value, Event.Type.ADD);
                    } else if (!Objects.equals(previous.get(key), value)) {
                        notify(subscription, path, key, value, Event.Type.UPDATE);
                    }
                });
            });
        } catch (RuntimeException e) {
            log.warn("RPC registry polling failed", e);
        }
    }

    private void updateConnectionState(boolean connected) {
        ConnectionState next = connected
                ? (state == null ? ConnectionState.CONNECTED : ConnectionState.RECONNECTED)
                : ConnectionState.DISCONNECTED;
        if ((connected && (state == ConnectionState.CONNECTED || state == ConnectionState.RECONNECTED))
                || next == state) {
            return;
        }
        state = next;
        connectionListeners.forEach(listener -> callListener(listener::onUpdate, next));
    }

    private void notify(Subscription subscription, String path, String key, String value, Event.Type type) {
        subscription.listeners.forEach(listener ->
                callListener(listener::notify, Event.builder().key(path).path(key).data(value).type(type).build()));
    }

    private <T> void callListener(Consumer<T> listener, T event) {
        try {
            listener.accept(event);
        } catch (RuntimeException e) {
            log.warn("RPC registry listener failed", e);
        }
    }

    @Override
    public boolean acquireLock(String key) {
        return false;
    }

    @Override
    public boolean acquireLock(String key, long timeout) {
        return false;
    }

    @Override
    public boolean releaseLock(String key) {
        return false;
    }

    @Override
    public synchronized void close() throws IOException {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        subscriptions.clear();
        if (state != null) {
            updateConnectionState(false);
        }
        state = null;
        connectionListeners.clear();
    }

    private static class Subscription {
        final CopyOnWriteArrayList<SubscribeListener> listeners = new CopyOnWriteArrayList<>();
        /**
         * 在轮询线程收到完整快照的监听器。
         */
        final CopyOnWriteArrayList<Consumer<RegistrySnapshot>> snapshots = new CopyOnWriteArrayList<>();

        /**
         * 上一次成功读取的快照。
         */
        Map<String, String> values = Collections.emptyMap();
    }
}
