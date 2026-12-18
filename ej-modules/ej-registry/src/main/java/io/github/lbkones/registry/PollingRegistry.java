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
package io.github.lbkones.registry;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 为没有主动推送能力的注册后端提供轮询订阅。子类负责连接探测和读写，
 * 本类在每个实例的单个调度线程上比较各路径的快照，生成新增、更新和删除事件。
 * 可从其他线程增删监听器，回调应尽快返回。持有者在退出时关闭实例并释放调度线程。
 */
@Slf4j
public abstract class PollingRegistry extends AbstractRegistry {
    /**
     * 沿用原 RPC 轮询线程的监控名称，执行器和线程工厂使用同一前缀。
     */
    private static final String POLL_THREAD_PREFIX = "e4j-rpc-registry-";

    private final long periodMillis;
    private final Map<String, Subscription> subscriptions = new ConcurrentHashMap<>();
    private final Collection<ConnectionListener> connectionListeners = new CopyOnWriteArrayList<>();
    private final Object pollingLock = new Object();
    private volatile ScheduledExecutorService executor;
    private volatile boolean pollingEnabled;
    private ConnectionState state;

    /**
     * 保存轮询间隔，实际调度线程延迟到客户端就绪且存在订阅时创建。
     *
     * @param periodMillis 上次轮询结束到下次开始的间隔，单位毫秒，必须大于零
     * @param namespace 非空业务命名空间，仅用于业务节点注册
     * @param ttlMillis 心跳租期，单位毫秒，必须为正数
     * @throws IllegalArgumentException 命名空间为空或时间间隔非正数
     */
    protected PollingRegistry(long periodMillis, String namespace, long ttlMillis) {
        super(namespace, ttlMillis);
        if (periodMillis <= 0) {
            throw new IllegalArgumentException("注册中心轮询间隔必须为正数");
        }
        this.periodMillis = periodMillis;
    }

    /**
     * 启动时接管已登记的订阅。仅发送心跳、主动发现或写入注册路径时无需分配轮询线程。
     *
     * @return 后端已允许启用订阅时返回真
     */
    @Override
    protected boolean open() {
        pollingEnabled = true;
        ensurePolling();
        return true;
    }

    /**
     * 只有订阅或连接监听需要后台探测。单独保护轮询线程的创建和关闭，
     * 订阅者可能持有策略缓存锁，而轮询通知会反向刷新该缓存，不能在此等待通知持有的客户端锁。
     */
    private void ensurePolling() {
        synchronized (pollingLock) {
            if (!pollingEnabled || executor != null || (subscriptions.isEmpty() && connectionListeners.isEmpty())) {
                return;
            }
            executor = Easy4jThreads.newSingleThreadScheduledExecutor(
                    POLL_THREAD_PREFIX,
                    new NamedThreadFactory(POLL_THREAD_PREFIX, true)
            );
            executor.scheduleWithFixedDelay(this::poll, 0, periodMillis, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * 在连接状态变化时按登记顺序通知，同一监听器可重复登记，关闭时统一清理。
     *
     * @param listener 非空连接状态监听器
     * @throws NullPointerException 监听器为空
     */
    @Override
    public void addConnectionStateListener(ConnectionListener listener) {
        connectionListeners.add(Objects.requireNonNull(listener, "listener"));
        ensurePolling();
    }

    /**
     * 在规范化后的路径上登记增量监听器。同一路径的监听器共享上次快照，
     * 后加入的监听器从下一次变化开始接收事件。
     *
     * @param path 待监听的非空注册路径
     * @param listener 非空事件监听器，相同监听器只登记一次
     * @throws NullPointerException 路径或监听器为空
     */
    @Override
    public void subscribe(String path, SubscribeListener listener) {
        Objects.requireNonNull(listener, "listener");
        subscriptions.compute(normalize(path), (key, existing) -> {
            Subscription subscription = existing == null ? new Subscription() : existing;
            subscription.listeners.addIfAbsent(listener);
            return subscription;
        });
        ensurePolling();
    }

    /**
     * 在路径下的数据发生变化时接收只读完整快照。同一监听器只登记一次。
     *
     * @param path 待监听的非空注册路径
     * @param listener 接收路径快照的非空监听器
     * @throws NullPointerException 路径或监听器为空
     */
    @Override
    public void subscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        subscriptions.computeIfAbsent(normalize(path), ignored -> new Subscription())
                .snapshots.addIfAbsent(Objects.requireNonNull(listener, "listener"));
        ensurePolling();
    }

    /**
     * 查询本地是否存在该路径的订阅，不访问后端。
     *
     * @param path 待检查的非空注册路径
     * @return 已登记增量或快照订阅时返回 true
     */
    @Override
    public boolean isSubscribe(String path) {
        return subscriptions.containsKey(normalize(path));
    }

    /**
     * 移除该路径的全部订阅与上次快照，已开始的回调允许执行完毕。
     *
     * @param path 要取消的非空注册路径
     */
    @Override
    public void unsubscribe(String path) {
        subscriptions.remove(normalize(path));
    }

    /**
     * 只移除指定监听器，保留同路径的其他订阅。
     *
     * @param path 已订阅的非空注册路径
     * @param listener 要移除的增量监听器，不存在时忽略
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
     *
     * @param path 已订阅的非空注册路径
     * @param listener 要移除的快照监听器，不存在时忽略
     */
    @Override
    public void unsubscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        subscriptions.computeIfPresent(normalize(path), (key, subscription) -> {
            subscription.snapshots.remove(listener);
            return subscription.listeners.isEmpty() && subscription.snapshots.isEmpty() ? null : subscription;
        });
    }

    /**
     * 读取多个订阅路径的快照。默认逐个调用单路径读取，后端可覆盖为批量查询。
     *
     * @param paths 当前需要轮询的路径集合，可能为空
     * @return 每个路径的完整快照，空路径也应返回空映射以识别删除事件
     */
    protected Map<String, Map<String, String>> snapshots(Collection<String> paths) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        paths.forEach(path -> result.put(path, snapshot(path)));
        return result;
    }

    /**
     * 检查连接状态后比较各订阅的快照。单个监听器抛出的运行时异常由回调入口记录，其他监听器仍可收到通知。
     */
    private synchronized void poll() {
        if (executor == null || (subscriptions.isEmpty() && connectionListeners.isEmpty())) {
            return;
        }
        try {
            if (!isConnected()) {
                updateConnectionState(false);
                return;
            }
            updateConnectionState(true);
            /*
             * 批量读取期间允许取消订阅。拿到结果后再次检查路径是否仍有人订阅，
             * 先通知完整快照，再按删除、新增或更新的顺序发出增量事件。
             */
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
            log.warn("注册中心轮询失败，将在下一轮重新读取", e);
        }
    }

    /**
     * 在轮询或关闭时发布连接状态变化，重复探测到相同状态时跳过通知。
     *
     * @param connected 本次探测是否可用，关闭时传 false
     */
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

    /**
     * 为每个增量监听器构造独立事件，隔离对可变事件对象的修改。
     *
     * @param subscription 当前路径下仍有效的订阅
     * @param path 原始订阅前缀
     * @param key 发生变化的完整记录路径
     * @param value 本次注册值，删除时为旧值
     * @param type 对比快照得到的变化类型
     */
    private void notify(Subscription subscription, String path, String key, String value, Event.Type type) {
        subscription.listeners.forEach(listener -> callListener(listener::notify, Event.builder()
                .key(path)
                .path(key)
                .data(value)
                .type(type)
                .build()));
    }

    /**
     * 在当前线程调用监听器，隔离单个回调的运行时异常，继续通知其他订阅者。
     *
     * @param listener 待通知的回调
     * @param event 本次连接状态、增量事件或完整快照
     * @param <T> 监听器接收的数据类型
     */
    private <T> void callListener(Consumer<T> listener, T event) {
        try {
            listener.accept(event);
        } catch (RuntimeException e) {
            log.warn("注册中心监听器处理通知失败", e);
        }
    }

    /**
     * 与轮询互斥地停止执行器，清除已有订阅和快照。已有连接状态时先发出必要的
     * 断开通知，再清除状态监听器。允许重复关闭，子类仍需释放自身持有的后端资源。
     */
    @Override
    protected void release() {
        synchronized (pollingLock) {
            pollingEnabled = false;
            if (executor != null) {
                executor.shutdownNow();
                executor = null;
            }
        }
        subscriptions.clear();
        if (state != null) {
            updateConnectionState(false);
        }
        state = null;
        connectionListeners.clear();
    }

    /**
     * 单个规范化路径的监听集合与上次成功读取的数据。多个线程可增删监听器，
     * 只有轮询线程在比较前后两次状态时替换快照。
     */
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
