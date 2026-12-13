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
package easy4j.infra.rpc.registry.nacos;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import com.alibaba.nacos.api.naming.listener.EventListener;
import com.alibaba.nacos.api.naming.listener.NamingEvent;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import com.alibaba.nacos.api.naming.pojo.ListView;
import easy4j.infra.rpc.config.NacosRegistryConfig;
import easy4j.infra.rpc.enums.RegisterInfoType;
import easy4j.infra.rpc.exception.RegistryException;
import easy4j.infra.rpc.registry.Registry;
import easy4j.infra.rpc.registry.ConnectionListener;
import easy4j.infra.rpc.registry.ConnectionState;
import easy4j.infra.rpc.registry.SubscribeListener;
import easy4j.infra.rpc.registry.Event;
import easy4j.infra.rpc.registry.RegistrySnapshot;
import lombok.extern.slf4j.Slf4j;
import easy4j.infra.rpc.utils.Host;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 将 RPC 路径映射为 Nacos Naming 服务和实例。
 * 节点使用配置分组中的临时实例，治理配置使用分组名加 _POLICY 的持久实例。实例地址来自路径，注册值保存在实例元数据中。
 */
@Slf4j
public class NacosRegistry implements Registry {
    /**
     * 实例元数据中保存注册值的键。
     */
    private static final String VALUE = "easy4j.rpc.value";
    /**
     * 列举服务时每次向 Naming 请求的条数。
     */
    private static final int PAGE_SIZE = 100;
    /**
     * Naming 连接及业务分组配置。
     */
    private final NacosRegistryConfig config;
    /**
     * Nacos Naming 连接，关闭时阻止新的订阅与回调。
     */
    private volatile NamingService naming;

    /**
     * 每个服务分组只维护一个 SDK 订阅。
     */
    private final Map<String, Subscription> subscriptions = new ConcurrentHashMap<>();

    /**
     * 通知后端连接状态的监听器。
     */
    private final CopyOnWriteArrayList<ConnectionListener> connectionListeners = new CopyOnWriteArrayList<>();

    /**
     * 按接收顺序处理推送及重连补拉的执行器。
     */
    private volatile ScheduledExecutorService notifications;

    /**
     * 最近的连接状态，仅在通知线程内访问。
     */
    private ConnectionState state;

    /**
     * 重连补拉失败时等待下一次连接检查重试。
     */
    private boolean reconcile;

    /**
     * 创建基于 Nacos 原生发布订阅机制的注册中心。
     */

    public NacosRegistry(NacosRegistryConfig config) {
        this.config = config;
        if (config.getConnectTimeout() <= 0 || config.getCheckPeriod() <= 0 || StrUtil.isBlank(config.getGroup())) {
            throw new IllegalArgumentException("Nacos registry requires a group and a positive connect timeout");
        }
    }

    /**
     * 使用已经配置的 Naming 连接，便于验证订阅生命周期。
     */
    NacosRegistry(NacosRegistryConfig config, NamingService naming) {
        this(config);
        this.naming = Objects.requireNonNull(naming);
    }

    /**
     * 创建 Naming 连接并启动连接状态检查。
     */
    @Override
    public synchronized void start() {
        if (naming == null) {
            ConnectionString connection = config.resolveConnection();
            if (StrUtil.isBlank(connection.url())) {
                throw new RegistryException("Configure easy4j.rpc.registry-nacos.server-addr");
            }
            Properties properties = new Properties();
            properties.setProperty(PropertyKeyConst.SERVER_ADDR, connection.url());
            setProperty(properties, PropertyKeyConst.NAMESPACE, config.getNamespace());
            setProperty(properties, PropertyKeyConst.USERNAME, connection.username());
            setProperty(properties, PropertyKeyConst.PASSWORD, connection.password());
            try {
                naming = NamingFactory.createNamingService(properties);
                connectUntilTimeout(Duration.ofMillis(config.getConnectTimeout()));
            } catch (NacosException | RuntimeException e) {
                try {
                    close();
                } catch (IOException closeError) {
                    e.addSuppressed(closeError);
                }
                throw new RegistryException("Cannot start the Nacos RPC registry", e);
            }
        }
        if (notifications == null) {
            notifications = Easy4jThreads.newSingleThreadScheduledExecutor(
                    "e4j-rpc-nacos-events-", new NamedThreadFactory("e4j-rpc-nacos-events-", true));
            notifications.scheduleWithFixedDelay(this::checkConnection, 0, config.getCheckPeriod(), TimeUnit.MILLISECONDS);
        }
    }

    /**
     * 等待 Naming 连接就绪，避免订阅落到尚不可用的客户端。
     */
    @Override
    public void connectUntilTimeout(Duration timeout) {
        long begin = System.nanoTime();
        long budget = timeout.isNegative() || timeout.isZero() ? Long.MAX_VALUE : timeout.toNanos();
        while (!isConnected()) {
            long remaining = budget - (System.nanoTime() - begin);
            if (remaining <= 0) {
                throw new RegistryException("RPC Nacos connection timed out after " + timeout);
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RegistryException("Interrupted while connecting to RPC Nacos", e);
            }
        }
    }

    /**
     * 注册按实例变化通知的监听器。
     */
    @Override
    public void subscribe(String path, SubscribeListener listener) {
        addSubscription(path, subscription -> subscription.listeners.addIfAbsent(Objects.requireNonNull(listener)));
    }

    /**
     * 注册接收完整实例快照的监听器。
     */
    @Override
    public void subscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        addSubscription(path, subscription -> subscription.snapshots.addIfAbsent(Objects.requireNonNull(listener)));
    }

    /**
     * 创建或共享服务级 SDK 订阅，首次补拉和推送使用同一执行队列。
     */
    private synchronized void addSubscription(String key, Consumer<Subscription> addListener) {
        String path = normalize(key);
        Subscription existing = subscriptions.get(path);
        if (existing != null) {
            addListener.accept(existing);
            return;
        }
        Path parsed = new Path(path);
        if (parsed.service == null || parsed.host != null) {
            throw new RegistryException("Nacos subscription requires a service path: " + path);
        }
        Subscription subscription = new Subscription(path, parsed);
        addListener.accept(subscription);
        subscriptions.put(path, subscription);
        try {
            client().subscribe(parsed.service, parsed.group, subscription.nativeListener);
            enqueue(() -> {
                if (!subscription.received && subscriptions.get(path) == subscription) {
                    reconcile(subscription, RegistrySnapshot.Source.INITIAL);
                }
            });
        } catch (NacosException | RuntimeException e) {
            subscriptions.remove(path, subscription);
            throw new RegistryException("Cannot subscribe to Nacos RPC key " + path, e);
        }
    }

    /**
     * 判断该服务路径是否存在订阅。
     */
    @Override
    public boolean isSubscribe(String path) {
        return subscriptions.containsKey(normalize(path));
    }

    /**
     * 移除本地订阅，同时取消服务对应的原生监听。
     */
    @Override
    public synchronized void unsubscribe(String path) {
        Subscription subscription = subscriptions.remove(normalize(path));
        if (subscription != null && naming != null) {
            try {
                client().unsubscribe(subscription.parsed.service, subscription.parsed.group, subscription.nativeListener);
            } catch (NacosException e) {
                throw new RegistryException("Cannot remove Nacos RPC subscription " + path, e);
            }
        }
    }

    /**
     * 移除单个监听器，最后一个本地订阅释放时取消 Naming 监听。
     */
    @Override
    public synchronized void unsubscribe(String path, SubscribeListener listener) {
        Subscription subscription = subscriptions.get(normalize(path));
        if (subscription != null) {
            subscription.listeners.remove(listener);
            if (subscription.listeners.isEmpty() && subscription.snapshots.isEmpty()) {
                unsubscribe(path);
            }
        }
    }

    /**
     * 移除快照监听器，并回收不再使用的 Naming 订阅。
     */
    @Override
    public synchronized void unsubscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        Subscription subscription = subscriptions.get(normalize(path));
        if (subscription != null) {
            subscription.snapshots.remove(listener);
            if (subscription.listeners.isEmpty() && subscription.snapshots.isEmpty()) {
                unsubscribe(path);
            }
        }
    }

    /**
     * 注册连接状态监听器。
     */
    @Override
    public void addConnectionStateListener(ConnectionListener listener) {
        connectionListeners.add(Objects.requireNonNull(listener));
    }

    /**
     * 周期任务只检查连接，健康连接上的实例发现全部由推送驱动。
     */
    private void checkConnection() {
        try {
            boolean connected = isConnected();
            if (!connected && state != ConnectionState.DISCONNECTED) {
                state = ConnectionState.DISCONNECTED;
                connectionListeners.forEach(listener -> safely(() -> listener.onUpdate(ConnectionState.DISCONNECTED)));
            } else if (connected && (state == null || state == ConnectionState.DISCONNECTED)) {
                ConnectionState next = state == null ? ConnectionState.CONNECTED : ConnectionState.RECONNECTED;
                reconcile |= next == ConnectionState.RECONNECTED;
                state = next;
                connectionListeners.forEach(listener -> safely(() -> listener.onUpdate(next)));
            }
            if (connected && reconcile) {
                reconcile = false;
                subscriptions.values().forEach(item -> reconcile(item, RegistrySnapshot.Source.RECONNECT));
            }
        } catch (RuntimeException e) {
            log.warn("Cannot check Nacos RPC connection", e);
        }
    }

    /**
     * 首读或重连时直接读取快照，失败时留待下一次连接检查重试。
     */
    private void reconcile(Subscription subscription, RegistrySnapshot.Source source) {
        try {
            long before = subscription.arrived.get();
            if (before != subscription.applied) {
                // 先让已入队的推送更新快照，再重新核对远端状态。
                reconcile = true;
                return;
            }
            Map<String, String> current = snapshot(subscription.path);
            if (before == subscription.arrived.get()) {
                publish(subscription, current, source);
            } else {
                // 读取期间收到推送，放弃这次读取，防止快照倒退。
                reconcile = true;
            }
        } catch (RuntimeException e) {
            reconcile = true;
            log.warn("Cannot reconcile Nacos RPC subscription {}", subscription.path, e);
        }
    }

    /**
     * 由通知线程发布完整快照，并向旧监听接口发送逐项变化。
     */
    private void publish(Subscription subscription, Map<String, String> values, RegistrySnapshot.Source source) {
        if (subscriptions.get(subscription.path) != subscription) {
            return;
        }
        Map<String, String> previous = subscription.values;
        Map<String, String> current = Map.copyOf(values);
        boolean first = !subscription.received;
        subscription.received = true;
        subscription.values = current;
        if (first || !previous.equals(current)) {
            RegistrySnapshot snapshot = new RegistrySnapshot(current, source);
            subscription.snapshots.forEach(listener -> safely(() -> listener.accept(snapshot)));
        }
        previous.forEach((key, value) -> {
            if (!current.containsKey(key)) {
                notify(subscription, key, value, Event.Type.REMOVE);
            }
        });
        current.forEach((key, value) -> {
            if (!previous.containsKey(key)) {
                notify(subscription, key, value, Event.Type.ADD);
            } else if (!value.equals(previous.get(key))) {
                notify(subscription, key, value, Event.Type.UPDATE);
            }
        });
    }

    /**
     * 构造统一的变更事件并隔离监听器异常。
     */
    private void notify(Subscription subscription, String key, String value, Event.Type type) {
        Event event = Event.builder().key(subscription.path).path(key).data(value).type(type).build();
        subscription.listeners.forEach(listener -> safely(() -> listener.notify(event)));
    }

    /**
     * 安排 SDK 回调工作，关闭后拒绝旧连接的回调。
     */
    private void enqueue(Runnable task) {
        ScheduledExecutorService executor = notifications;
        if (executor != null) {
            try {
                executor.execute(() -> safely(task));
            } catch (RejectedExecutionException ignored) {
                // 通知执行器正在关闭，旧回调无需重放。
            }
        }
    }

    /**
     * 防止监听器异常中断后续订阅事件。
     */
    private void safely(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.warn("Nacos RPC subscription listener failed", e);
        }
    }

    /**
     * 获取注册路径的直接子项。
     */
    @Override
    public Collection<String> children(String path) {
        String prefix = normalize(path) + "/";
        Collection<String> children = new LinkedHashSet<>();
        for (String key : snapshot(path).keySet()) {
            if (key.startsWith(prefix)) {
                String remainder = key.substring(prefix.length());
                int slash = remainder.indexOf('/');
                children.add(slash < 0 ? remainder : remainder.substring(0, slash));
            }
        }
        return children;
    }

    /**
     * 一次读出服务路径的直接子项和值。
     */
    @Override
    public Map<String, String> entries(String path) {
        String prefix = normalize(path) + "/";
        Map<String, String> values = snapshot(path);
        values.keySet().removeIf(key -> !key.startsWith(prefix) || key.indexOf('/', prefix.length()) >= 0);
        return values;
    }

    /**
     * 移除路径末尾多余斜线。
     */
    private static String normalize(String path) {
        Objects.requireNonNull(path, "path");
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    /**
     * Nacos 注册中心不提供路径锁。
     */
    @Override
    public boolean acquireLock(String key) {
        return false;
    }

    /**
     * Nacos 注册中心不提供带等待预算的路径锁。
     */
    @Override
    public boolean acquireLock(String key, long timeout) {
        return false;
    }

    /**
     * Nacos 注册中心没有路径锁可释放。
     */
    @Override
    public boolean releaseLock(String key) {
        return false;
    }

    /**
     * 仅向 SDK 提供非空的可选连接属性。
     */
    private static void setProperty(Properties properties, String name, String value) {
        if (StrUtil.isNotBlank(value)) {
            properties.setProperty(name, value);
        }
    }

    /**
     * 通过 SDK 探测当前 Naming 连接状态。
     */
    @Override
    public boolean isConnected() {
        NamingService client = naming;
        return client != null && "UP".equalsIgnoreCase(client.getServerStatus());
    }

    /**
     * 按服务及实例地址读取单条注册记录。
     */
    @Override
    public String get(String key) {
        return snapshot(normalize(key)).get(normalize(key));
    }

    /**
     * 判断远端是否有指定的注册记录。
     */
    @Override
    public boolean exists(String key) {
        return get(key) != null;
    }

    /**
     * 将注册值写入临时节点或持久治理实例。
     */
    @Override
    public void put(String key, String value, boolean deleteOnDisconnect) {
        Path path = new Path(key);
        Instance instance = path.instance();
        if (deleteOnDisconnect != path.node) {
            throw new RegistryException("Nacos RPC nodes are ephemeral and service policies are persistent");
        }
        instance.addMetadata(VALUE, Objects.requireNonNull(value, "value"));
        try {
            client().registerInstance(path.service, path.group, instance);
        } catch (NacosException e) {
            throw new RegistryException("Cannot register Nacos RPC key " + key, e);
        }
    }

    /**
     * 撤销指定节点或治理实例。
     */
    @Override
    public void delete(String key) {
        Path path = new Path(key);
        try {
            client().deregisterInstance(path.service, path.group, path.instance());
        } catch (NacosException e) {
            throw new RegistryException("Cannot remove Nacos RPC key " + key, e);
        }
    }

    /**
     * 查询健康节点或持久化治理策略，用于首次加载、显式读取和重连补拉。
     */
    protected Map<String, String> snapshot(String key) {
        Path path = new Path(key);
        Map<String, String> values = new LinkedHashMap<>();
        try {
            for (String service : path.service == null ? services(path.group) : Collections.singletonList(path.service)) {
                List<Instance> instances = path.node
                        ? client().selectInstances(service, path.group, true, false)
                        : client().getAllInstances(service, path.group, false);
                values.putAll(instanceValues(path, service, instances));
            }
            return values;
        } catch (NacosException e) {
            throw new RegistryException("Cannot discover Nacos RPC key " + key, e);
        }
    }

    /**
     * 将查询或推送的实例映射为统一键值，节点过滤健康与启用标记。
     */
    private Map<String, String> instanceValues(Path path, String service, List<Instance> instances) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Instance instance : instances) {
            if (path.node && (!instance.isHealthy() || !instance.isEnabled())) {
                continue;
            }
            Host host = new Host(instance.getIp(), instance.getPort());
            String value = instance.getMetadata().get(VALUE);
            if (value != null && (path.host == null || path.host.equals(host))) {
                values.put(path.type.wrap(service, host), value);
            }
        }
        return values;
    }

    /**
     * 分页枚举指定 Naming 分组的所有服务。
     */
    private List<String> services(String group) throws NacosException {
        List<String> services = new ArrayList<>();
        for (int page = 1; ; page++) {
            ListView<String> result = client().getServicesOfServer(page, PAGE_SIZE, group);
            services.addAll(result.getData());
            if (result.getData().isEmpty() || services.size() >= result.getCount()) {
                return services;
            }
        }
    }

    /**
     * 返回当前连接，尚未启动时拒绝注册中心操作。
     */
    private NamingService client() {
        NamingService client = naming;
        if (client == null) {
            throw new RegistryException("Nacos RPC registry has not started");
        }
        return client;
    }

    /**
     * 停止通知与补拉并释放 Naming 客户端。
     */
    @Override
    public synchronized void close() throws IOException {
        ScheduledExecutorService executor = notifications;
        notifications = null;
        if (executor != null) {
            executor.shutdownNow();
        }
        subscriptions.clear();
        connectionListeners.clear();
        state = null;
        reconcile = false;
        NamingService client = naming;
        naming = null;
        if (client != null) {
            try {
                client.shutDown();
            } catch (NacosException e) {
                throw new IOException("Cannot close Nacos RPC registry", e);
            }
        }
    }

    /**
     * 同一个服务的原生监听及其对应的本地订阅。
     */
    private final class Subscription {
        /**
         * 服务或治理分组的业务路径。
         */
        private final String path;

        /**
         * SDK 订阅所需的服务名和分组名。
         */
        private final Path parsed;

        /**
         * 接收单节点增删改的监听器。
         */
        private final CopyOnWriteArrayList<SubscribeListener> listeners = new CopyOnWriteArrayList<>();

        /**
         * 接收完整节点快照的监听器。
         */
        private final CopyOnWriteArrayList<Consumer<RegistrySnapshot>> snapshots = new CopyOnWriteArrayList<>();

        /**
         * 已在通知线程发布的上一次完整快照。
         */
        private Map<String, String> values = Map.of();

        /**
         * 区分初始空快照和已经加载过的空快照。
         */
        private boolean received;

        /**
         * SDK 收到推送时递增，用于识别补拉与推送交错。
         */
        private final AtomicLong arrived = new AtomicLong();

        /**
         * 最近应用的推送序号，只在通知线程修改。
         */
        private long applied;

        /**
         * 保留原生监听器实例，准确取消对应订阅。
         */
        private final EventListener nativeListener;

        /**
         * 创建将 SDK 推送转发到串行通知线程的订阅。
         */
        private Subscription(String path, Path parsed) {
            this.path = path;
            this.parsed = parsed;
            this.nativeListener = event -> {
                if (event instanceof NamingEvent namingEvent) {
                    long sequence = arrived.incrementAndGet();
                    List<Instance> instances = List.copyOf(namingEvent.getInstances());
                    enqueue(() -> {
                        if (sequence > applied) {
                            applied = sequence;
                            publish(this, instanceValues(parsed, parsed.service, instances), RegistrySnapshot.Source.PUSH);
                        }
                    });
                }
            };
        }
    }

    /**
     * 解析 RPC 路径到 Naming 分组、服务及地址的映射。
     */
    private class Path {
        /**
         * 节点或治理路径的类型。
         */
        final RegisterInfoType type;
        /**
         * 是否使用临时注册实例。
         */
        final boolean node;
        /**
         * Naming 分组名。
         */
        final String group;
        /**
         * Naming 服务名，根路径不含此参数。
         */
        final String service;
        /**
         * 目标地址，服务级路径不含地址。
         */
        final Host host;

        /**
         * 校验并拆解 RPC 注册路径。
         */
        Path(String path) {
            String[] segments = normalize(path).split("/", -1);
            if (segments.length < 3 || segments.length > 5 || !segments[0].isEmpty() || !"e4j".equals(segments[1])
                    || !("node".equals(segments[2]) || "service".equals(segments[2]))) {
                throw new RegistryException("Unsupported Nacos RPC path " + path);
            }
            node = "node".equals(segments[2]);
            type = node ? RegisterInfoType.NODE : RegisterInfoType.SERVICE;
            group = node ? config.getGroup() : config.getGroup() + "_POLICY";
            service = segments.length > 3 ? segments[3] : null;
            host = segments.length > 4 ? new Host(segments[4]) : null;
        }

        /**
         * 根据 RPC 地址创建对应的 Naming 实例。
         */
        Instance instance() {
            if (StrUtil.isBlank(service) || host == null) {
                throw new RegistryException("A Nacos RPC instance requires a service and an address");
            }
            Instance instance = new Instance();
            instance.setIp(host.getIp());
            instance.setPort(host.getPort());
            instance.setEphemeral(node);
            return instance;
        }
    }
}
