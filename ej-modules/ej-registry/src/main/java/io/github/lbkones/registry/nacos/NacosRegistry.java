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
package io.github.lbkones.registry.nacos;

import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.listener.EventListener;
import com.alibaba.nacos.api.naming.listener.NamingEvent;
import com.alibaba.nacos.api.naming.pojo.Instance;
import com.alibaba.nacos.api.naming.pojo.ListView;
import io.github.lbkones.registry.AbstractRegistry;
import io.github.lbkones.registry.ConnectionListener;
import io.github.lbkones.registry.ConnectionState;
import io.github.lbkones.registry.Event;
import io.github.lbkones.registry.RegisterInfoType;
import io.github.lbkones.registry.RegistryAddress;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryException;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.registry.RegistrySnapshot;
import io.github.lbkones.registry.SubscribeListener;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 将共享注册路径映射为 Nacos Naming 服务和实例，注册值按原文存入实例元数据。
 * 节点使用业务分组中的临时实例，治理策略使用分组名加 _POLICY 的持久实例。
 * 同一客户端可并发读写，订阅推送与断线补拉由单个通知线程顺序处理。
 * 使用方在注册和订阅前启动客户端，退出时关闭它以释放线程及 Naming 连接。
 */
@Slf4j
public class NacosRegistry extends AbstractRegistry {
    /**
     * 保留原有实例元数据键，保证迁移前后的提供方和订阅方能够互相读取。
     */
    private static final String VALUE = "easy4j.rpc.value";

    /**
     * 路径注册与按名称注册都将持久策略放入同一规则派生的独立分组，避免与临时实例混用。
     */
    private static final String POLICY_GROUP_SUFFIX = "_POLICY";

    /**
     * 服务前缀隔离按名称发现的节点，策略元数据按稳定编号关联端口变化前后的同一节点。
     */
    private static final String NODE_SERVICE_PREFIX = "e4j-nodes-";
    private static final String NODE_ID = "easy4j.node.id";

    private final String nodeService;
    private final String livePath;
    private final String policyGroup;
    private final Set<String> published = new HashSet<>();

    /**
     * Naming 客户端报告的可用状态。连接探测和断线恢复都按此状态判断。
     */
    private static final String SERVER_UP = "UP";

    /**
     * 推送通知和断线补拉共用一个执行器，监控标识与线程名称保持一致。
     */
    private static final String EVENT_THREAD_PREFIX = "e4j-registry-nacos-events-";

    /**
     * Naming 的服务列表从第一页开始，每页最多读取一百个服务名。
     */
    private static final int FIRST_PAGE = 1;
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
     *
     * @param config 非空连接与分组配置，启动后不应修改
     * @throws IllegalArgumentException 分组为空或超时、检查周期不为正数
     */
    public NacosRegistry(NacosRegistryConfig config) {
        this(config, RegistryConfig.DEFAULT_NODE_NAMESPACE, RegistryConfig.DEFAULT_NODE_TTL_MILLIS);
    }

    /**
     * 在同一 Naming 连接上承载路径订阅和业务节点。业务命名空间摘要只影响节点服务名，
     * 策略使用持久实例，分组与普通服务治理共用同一命名规则。
     *
     * @param config 非空连接与分组配置，启动后不应修改
     * @param namespace 业务命名空间，独立于 Nacos 的命名空间 ID
     * @param ttlMillis 心跳租期，单位毫秒，必须为正数
     * @throws IllegalArgumentException 分组、命名空间为空或时间间隔非正数
     */
    public NacosRegistry(NacosRegistryConfig config, String namespace, long ttlMillis) {
        super(namespace, ttlMillis);
        this.config = Objects.requireNonNull(config, "config");
        if (config.getConnectTimeout() <= 0 || config.getCheckPeriod() <= 0 || StrUtil.isBlank(config.getGroup())) {
            throw new IllegalArgumentException("Nacos 注册分组不能为空，连接超时和检查周期必须为正数");
        }
        nodeService = NODE_SERVICE_PREFIX + DigestUtil.sha256Hex(namespace);
        livePath = RegisterInfoType.NODE.wrap(nodeService, null);
        policyGroup = config.getGroup() + POLICY_GROUP_SUFFIX;
    }

    /**
     * 使用已经配置的 Naming 连接，便于验证订阅生命周期。
     *
     * @param config 用于识别分组和检查周期的非空配置
     * @param naming 已就绪的客户端，关闭注册中心时一并释放
     */
    NacosRegistry(NacosRegistryConfig config, NamingService naming) {
        this(config);
        this.naming = Objects.requireNonNull(naming);
    }

    /**
     * 创建 Naming 连接并启动连接状态检查。
     *
     * @return 连接与检查任务均已就绪时返回真
     * @throws RegistryException 未配置服务地址、建立连接失败或等待超时
     */
    @Override
    protected boolean open() {
        if (naming == null) {
            ConnectionString connection = config.resolveConnection();
            if (StrUtil.isBlank(connection.url())) {
                throw new RegistryException("请为 Nacos 注册中心设置 serverAddr");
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
                throw new RegistryException("无法启动 Nacos 注册中心", e);
            }
        }
        if (notifications == null) {
            notifications = Easy4jThreads.newSingleThreadScheduledExecutor(
                    EVENT_THREAD_PREFIX,
                    new NamedThreadFactory(EVENT_THREAD_PREFIX, true)
            );
            notifications.scheduleWithFixedDelay(this::checkConnection, 0, config.getCheckPeriod(), TimeUnit.MILLISECONDS);
        }
        return true;
    }

    /**
     * 注册按实例变化通知的监听器。
     *
     * @param path 不包含实例地址的服务级路径
     * @param listener 非空监听器，重复注册同一实例只保留一份
     * @throws RegistryException 路径不支持订阅或远程订阅失败
     */
    @Override
    public void subscribe(String path, SubscribeListener listener) {
        addSubscription(path, subscription ->
                subscription.listeners.addIfAbsent(Objects.requireNonNull(listener, "listener")));
    }

    /**
     * 注册接收完整实例快照的监听器。
     *
     * @param path 不包含实例地址的服务级路径
     * @param listener 非空监听器，与逐项变更监听共用同一原生订阅
     * @throws RegistryException 路径不支持订阅或远程订阅失败
     */
    @Override
    public void subscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        addSubscription(path, subscription ->
                subscription.snapshots.addIfAbsent(Objects.requireNonNull(listener, "listener")));
    }

    /**
     * 创建或共享服务级 SDK 订阅，首次补拉和推送使用同一执行队列。
     *
     * @param key 待订阅的非空服务路径
     * @param addListener 将本地监听器加入对应订阅的注册操作
     * @throws RegistryException 路径无效或远程订阅失败，失败时清理本地占位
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
            throw new RegistryException("Nacos 订阅需要服务级路径，当前路径 " + path);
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
            throw new RegistryException("无法订阅 Nacos 路径 " + path, e);
        }
    }

    /**
     * 判断该服务路径是否存在订阅。
     *
     * @param path 非空服务路径，忽略末尾斜杠
     * @return 本客户端已登记订阅时返回真
     */
    @Override
    public boolean isSubscribe(String path) {
        return subscriptions.containsKey(normalize(path));
    }

    /**
     * 移除本地订阅，同时取消服务对应的原生监听。
     *
     * @param path 已订阅的服务路径，未订阅时忽略
     * @throws RegistryException 取消 Naming 监听失败
     */
    @Override
    public synchronized void unsubscribe(String path) {
        Subscription subscription = subscriptions.remove(normalize(path));
        if (subscription != null && naming != null) {
            try {
                client().unsubscribe(subscription.parsed.service, subscription.parsed.group, subscription.nativeListener);
            } catch (NacosException e) {
                throw new RegistryException("无法取消 Nacos 订阅 " + path, e);
            }
        }
    }

    /**
     * 移除单个监听器，最后一个本地订阅释放时取消 Naming 监听。
     *
     * @param path 对应的服务路径
     * @param listener 原先注册的实例变更监听器
     * @throws RegistryException 取消 Naming 监听失败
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
     *
     * @param path 对应的服务路径
     * @param listener 原先注册的快照监听器
     * @throws RegistryException 取消 Naming 监听失败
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
     *
     * @param listener 由通知线程回调的非空监听器，关闭时一并移除
     */
    @Override
    public void addConnectionStateListener(ConnectionListener listener) {
        connectionListeners.add(Objects.requireNonNull(listener, "listener"));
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
            log.warn("检查 Nacos 注册中心连接失败", e);
        }
    }

    /**
     * 首读或重连时直接读取快照，失败时留待下一次连接检查重试。
     *
     * @param subscription 需要校验的订阅，已解除时丢弃结果
     * @param source 快照来源，区分初次加载和断线恢复
     */
    private void reconcile(Subscription subscription, RegistrySnapshot.Source source) {
        try {
            long before = subscription.arrived.get();
            if (before != subscription.applied) {
                /*
                 * 先让已入队的推送更新快照，再重新核对远端状态。
                 */
                reconcile = true;
                return;
            }
            Map<String, String> current = snapshot(subscription.path);
            if (before == subscription.arrived.get()) {
                publish(subscription, current, source);
            } else {
                /*
                 * 读取期间收到推送，放弃这次读取，防止快照倒退。
                 */
                reconcile = true;
            }
        } catch (RuntimeException e) {
            reconcile = true;
            log.warn("补拉 Nacos 订阅快照失败，路径 {}", subscription.path, e);
        }
    }

    /**
     * 由通知线程发布完整快照，并向旧监听接口发送逐项变化。
     *
     * @param subscription 本次回调所属的订阅
     * @param values 新读取的完整路径和值，允许空集合
     * @param source 推送、首次补拉或恢复连接后的补拉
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
     *
     * @param subscription 当前服务的订阅
     * @param key 变更实例的完整路径
     * @param value 变更后的值，删除事件使用最后一次已知值
     * @param type 新增、更新或删除
     */
    private void notify(Subscription subscription, String key, String value, Event.Type type) {
        Event event = Event.builder().key(subscription.path).path(key).data(value).type(type).build();
        subscription.listeners.forEach(listener -> safely(() -> listener.notify(event)));
    }

    /**
     * 安排 SDK 回调工作，关闭后拒绝旧连接的回调。
     *
     * @param task 交给串行通知线程执行的非空任务
     */
    private void enqueue(Runnable task) {
        ScheduledExecutorService executor = notifications;
        if (executor != null) {
            try {
                executor.execute(() -> safely(task));
            } catch (RejectedExecutionException ignored) {
                /*
                 * 通知执行器正在关闭，旧回调无需重放。
                 */
            }
        }
    }

    /**
     * 防止监听器异常中断后续订阅事件。
     *
     * @param task 单次监听或推送处理操作
     */
    private void safely(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.warn("Nacos 订阅回调失败", e);
        }
    }

    /**
     * 仅向 SDK 提供非空的可选连接属性。
     *
     * @param properties 当前连接的属性表，将就地更新
     * @param name SDK 属性名
     * @param value 待写入值，空白时保留 SDK 默认值
     */
    private static void setProperty(Properties properties, String name, String value) {
        if (StrUtil.isNotBlank(value)) {
            properties.setProperty(name, value);
        }
    }

    /**
     * 通过 SDK 探测当前 Naming 连接状态。
     *
     * @return 已启动且客户端报告 UP 时返回真
     */
    @Override
    public boolean isConnected() {
        NamingService client = naming;
        return client != null && SERVER_UP.equalsIgnoreCase(client.getServerStatus());
    }

    /**
     * 按服务及实例地址读取单条注册记录。
     *
     * @param key 实例的完整路径
     * @return 注册值，缺失或节点不可用时返回 null
     * @throws RegistryException 路径无效或读取失败
     */
    @Override
    public String get(String key) {
        Path path = new Path(key);
        if (path.host == null) {
            return null;
        }
        /*
         * 旧版 IPv6 键可能省略地址两侧的方括号，实例快照使用公共地址模型生成的规范键。
         */
        String normalized = path.type.wrap(path.service, path.host);
        return snapshot(normalized).get(normalized);
    }

    /**
     * 判断远端是否有指定的注册记录。
     *
     * @param key 实例的完整路径
     * @return 当前能够读到注册值时返回真
     * @throws RegistryException 路径无效或读取失败
     */
    @Override
    public boolean exists(String key) {
        return get(key) != null;
    }

    /**
     * 将注册值写入临时节点或持久治理实例。
     *
     * @param key 含服务名和地址的完整注册路径
     * @param value 非空注册值，由上层业务自行编码
     * @param deleteOnDisconnect 临时节点使用 true，持久策略使用 false
     * @throws RegistryException 路径与临时标记不一致、连接不可用或注册失败
     */
    @Override
    public void put(String key, String value, boolean deleteOnDisconnect) {
        Path path = new Path(key);
        Instance instance = path.instance();
        if (deleteOnDisconnect != path.node) {
            throw new RegistryException("Nacos 节点必须为临时实例，治理策略必须为持久实例");
        }
        instance.addMetadata(VALUE, Objects.requireNonNull(value, "value"));
        try {
            client().registerInstance(path.service, path.group, instance);
        } catch (NacosException e) {
            throw new RegistryException("写入 Nacos 注册记录失败，路径 " + key, e);
        }
    }

    /**
     * 撤销指定节点或治理实例。
     *
     * @param key 含服务名和地址的完整注册路径
     * @throws RegistryException 路径无效、连接不可用或注销失败
     */
    @Override
    public void delete(String key) {
        Path path = new Path(key);
        try {
            client().deregisterInstance(path.service, path.group, path.instance());
        } catch (NacosException e) {
            throw new RegistryException("删除 Nacos 注册记录失败，路径 " + key, e);
        }
    }

    /**
     * 查询健康节点或持久化治理策略，用于首次加载、显式读取和重连补拉。
     *
     * @param key 根路径、服务路径或实例路径
     * @return 完整注册路径到原始注册值的映射，空结果返回可修改的空表
     * @throws RegistryException 路径无效或远端读取失败
     */
    @Override
    protected Map<String, String> snapshot(String key) {
        Path path = new Path(key);
        Map<String, String> values = new LinkedHashMap<>();
        try {
            for (String service : path.service == null ? services(path.group) : List.of(path.service)) {
                List<Instance> instances = path.node
                        ? client().selectInstances(service, path.group, true, false)
                        : client().getAllInstances(service, path.group, false);
                values.putAll(instanceValues(path, service, instances));
            }
            return values;
        } catch (NacosException e) {
            throw new RegistryException("读取 Nacos 注册记录失败，路径 " + key, e);
        }
    }

    /**
     * 将查询或推送的实例映射为统一键值，节点过滤健康与启用标记。
     *
     * @param path 已解析的注册路径，含地址时仅保留对应实例
     * @param service 当前服务名
     * @param instances SDK 返回的实例集合，允许空集合
     * @return 具有注册元数据的可见实例，按 SDK 返回顺序映射
     */
    private Map<String, String> instanceValues(Path path, String service, List<Instance> instances) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Instance instance : instances) {
            if (path.node && (!instance.isHealthy() || !instance.isEnabled())) {
                continue;
            }
            String value = instance.getMetadata().get(VALUE);
            if (value == null) {
                continue;
            }
            RegistryAddress host = new RegistryAddress(instance.getIp(), instance.getPort());
            if (path.host == null || path.host.equals(host)) {
                values.put(path.type.wrap(service, host), value);
            }
        }
        return values;
    }

    /**
     * 分页枚举指定 Naming 分组的所有服务。
     *
     * @param group 业务分组或对应的治理分组
     * @return 按页合并的服务名列表，无服务时为空
     * @throws NacosException 任一页读取失败
     */
    private List<String> services(String group) throws NacosException {
        List<String> services = new ArrayList<>();
        for (int page = FIRST_PAGE; ; page++) {
            ListView<String> result = client().getServicesOfServer(page, PAGE_SIZE, group);
            services.addAll(result.getData());
            if (result.getData().isEmpty() || services.size() >= result.getCount()) {
                return services;
            }
        }
    }

    /**
     * 返回当前连接，尚未启动时拒绝注册中心操作。
     *
     * @return 由当前注册中心持有的 Naming 客户端
     * @throws RegistryException 客户端尚未启动或已关闭
     */
    private NamingService client() {
        NamingService client = naming;
        if (client == null) {
            throw new RegistryException("Nacos 注册中心尚未启动");
        }
        return client;
    }

    /**
     * 将本次心跳作为节点元数据整体更新，停用策略不会随心跳改变。
     *
     * @param node 待发布节点的可达主机和实际监听端口
     * @param value 序列化后的节点内容
     */
    @Override
    protected void publishNode(RegistryNode node, String value) {
        RegistryAddress address = new RegistryAddress(node.getHost(), node.getPort());
        String key = RegisterInfoType.NODE.wrap(nodeService, address);
        put(key, value, true);
        published.add(key);
    }

    /**
     * 从持久分组读取所有停用实例，不按健康状态过滤，避免离线或换端口时丢失策略。
     *
     * @return 当前业务命名空间中所有持久策略
     * @throws RegistryException Naming 查询失败
     */
    private List<Instance> policies() {
        try {
            return client().getAllInstances(nodeService, policyGroup, false);
        } catch (NacosException failure) {
            throw new RegistryException("无法查询 Nacos 节点停用策略", failure);
        }
    }

    /**
     * 合并健康节点与稳定编号对应的策略，后端查询失败时禁止使用不完整的策略分发。
     *
     * @return 用于按服务名索引的完整节点和停用编号
     */
    @Override
    protected Snapshot nodeSnapshot() {
        var live = entries(livePath);
        Set<String> paused = new HashSet<>();
        for (Instance policy : policies()) {
            String id = policy.getMetadata().get(NODE_ID);
            if (id != null) {
                paused.add(id);
            }
        }
        return new Snapshot(live, paused);
    }

    /**
     * 暂停时记录当前实例及其稳定编号，恢复时删除原策略实例，即使工作节点已经换端口。
     * 利用节点编号摘要区分复用同一地址的不同节点，持久策略与业务心跳分开维护。
     *
     * @param nodeId 要管理的非空节点编号
     * @param enabled 恢复为真，暂停为假
     * @throws IllegalStateException 新增停用策略时找不到在线节点
     * @throws RegistryException 策略读写失败
     */
    @Override
    protected void changeEnabled(String nodeId, boolean enabled) {
        try {
            for (Instance policy : policies()) {
                if (nodeId.equals(policy.getMetadata().get(NODE_ID))) {
                    if (enabled) {
                        client().deregisterInstance(nodeService, policyGroup, policy);
                    }
                    return;
                }
            }
            if (enabled) {
                return;
            }
            RegistryNode node = nodes().stream()
                    .filter(item -> nodeId.equals(item.getNodeId()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("停用前需要节点在线 " + nodeId));
            Instance policy = new Instance();
            policy.setIp(node.getHost());
            policy.setPort(node.getPort());
            policy.setEphemeral(false);
            policy.setClusterName(DigestUtil.sha256Hex(nodeId));
            policy.addMetadata(NODE_ID, nodeId);
            client().registerInstance(nodeService, policyGroup, policy);
        } catch (NacosException failure) {
            throw new RegistryException("无法更新 Nacos 节点分发策略", failure);
        }
    }

    /**
     * 停止通知与补拉，逐个注销当前会话发布的业务节点。有地址注销失败时仍关闭 Naming 连接，
     * 让服务端按临时实例的断线规则回收。
     *
     * @throws RegistryException 释放 Naming 连接失败，本地监听器已移除
     */
    @Override
    protected void release() {
        ScheduledExecutorService executor = notifications;
        notifications = null;
        if (executor != null) {
            executor.shutdownNow();
        }
        subscriptions.clear();
        connectionListeners.clear();
        state = null;
        reconcile = false;
        for (String key : published) {
            try {
                delete(key);
            } catch (RuntimeException failure) {
                log.warn("注销 Nacos 临时节点失败 {}", key, failure);
            }
        }
        published.clear();
        NamingService client = naming;
        naming = null;
        if (client != null) {
            try {
                client.shutDown();
            } catch (NacosException e) {
                throw new RegistryException("无法关闭 Nacos 注册中心", e);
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
         *
         * @param path 已规范化的服务级注册路径
         * @param parsed 与该路径对应的服务及分组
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
     * 将统一路径拆解为 Naming 分组、服务及地址，供订阅及单条读写共用。
     */
    private class Path {
        /**
         * 根路径之后依次只允许服务名和实例地址，服务根目录与服务订阅可省略后面的层级。
         */
        private static final int SERVICE_SEGMENT = 0;
        private static final int ADDRESS_SEGMENT = 1;
        private static final int MAX_SEGMENTS = ADDRESS_SEGMENT + 1;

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
        final RegistryAddress host;

        /**
         * 校验并拆解注册路径，按节点或治理类型选择 Naming 分组。
         *
         * @param path 非空注册路径，允许省略服务名和实例地址以读取上级目录
         * @throws RegistryException 路径不属于节点或治理目录、层级错误或服务名为空
         * @throws IllegalArgumentException 实例地址格式非法
         */
        Path(String path) {
            String normalized = normalize(path);
            String nodeRoot = RegisterInfoType.NODE.getRegisterPath();
            String policyRoot = RegisterInfoType.SERVICE.getRegisterPath();
            node = normalized.equals(nodeRoot) || normalized.startsWith(nodeRoot + SP.SLASH);
            if (!node && !normalized.equals(policyRoot) && !normalized.startsWith(policyRoot + SP.SLASH)) {
                throw new RegistryException("不支持的 Nacos 注册路径 " + path);
            }
            type = node ? RegisterInfoType.NODE : RegisterInfoType.SERVICE;
            group = node ? config.getGroup() : policyGroup;
            /*
             * 根路径只列举服务，服务路径用于订阅，实例路径再附加一个地址段。
             * 不拆分地址中的冒号，保留历史 IPv6 写法交由公共地址模型解析。
             */
            String suffix = normalized.substring(type.getRegisterPath().length());
            String[] parts = suffix.isEmpty()
                    ? SP.EMPTY_ARRAY
                    : StrUtil.splitLiteral(suffix.substring(SP.SLASH.length()), SP.SLASH);
            if (parts.length > MAX_SEGMENTS
                    || (parts.length > SERVICE_SEGMENT && StrUtil.isBlank(parts[SERVICE_SEGMENT]))) {
                throw new RegistryException("不支持的 Nacos 注册路径 " + path);
            }
            service = parts.length > SERVICE_SEGMENT ? parts[SERVICE_SEGMENT] : null;
            host = parts.length > ADDRESS_SEGMENT ? new RegistryAddress(parts[ADDRESS_SEGMENT]) : null;
        }

        /**
         * 根据实例地址创建对应的 Naming 实例。
         *
         * @return 带主机、端口及临时标记的新实例
         * @throws RegistryException 路径缺少服务名或具体地址
         */
        Instance instance() {
            if (StrUtil.isBlank(service) || host == null) {
                throw new RegistryException("Nacos 实例路径必须包含服务名和地址");
            }
            Instance instance = new Instance();
            instance.setIp(host.getIp());
            instance.setPort(host.getPort());
            instance.setEphemeral(node);
            return instance;
        }
    }
}
