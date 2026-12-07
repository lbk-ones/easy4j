package easy4j.infra.rpc.registry;

import cn.hutool.core.thread.NamedThreadFactory;
import easy4j.infra.rpc.exception.RegistryException;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * JDBC 和 Nacos 共用的轮询生命周期及订阅机制。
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
            executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("e4j-rpc-registry-", true));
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

    @Override
    public boolean isSubscribe(String path) {
        return subscriptions.containsKey(normalize(path));
    }

    @Override
    public void unsubscribe(String path) {
        subscriptions.remove(normalize(path));
    }

    protected abstract Map<String, String> snapshot(String path);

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
            subscriptions.forEach((path, subscription) -> {
                Map<String, String> previous = subscription.values;
                Map<String, String> current = snapshot(path);
                subscription.values = current;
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
    public synchronized void close() throws java.io.IOException {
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
        Map<String, String> values = Collections.emptyMap();
    }
}
