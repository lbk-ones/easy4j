package io.github.lbkones.registry;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 统一管理 JDBC 与 Nacos 的连接、路径查询、节点租约和启停策略。一个节点的一次心跳覆盖其全部服务，
 * 接收方从同一批快照构建按服务名索引的不可变路由，避免每次分发都访问注册后端。
 * 客户端定时调用心跳，容器退出时应主动关闭，JVM 停机钩子用于兜底清理。
 * 同一命名空间的各进程需要使用相同的租期和同步的系统时钟。
 */
@Slf4j
public abstract class AbstractRegistry implements Registry {
    /**
     * 按租期的四分之一刷新路由，短租期至少保留一个毫秒的缓存窗口，长租期最多缓存一秒。
     * 单个节点的实际过期时间仍会进一步缩短本次快照的可用时间。
     */
    private static final int INDEX_REFRESHES_PER_LEASE = 4;
    private static final long MIN_INDEX_LIFETIME_MILLIS = 1;
    private static final long MAX_INDEX_LIFETIME_MILLIS = TimeUnit.SECONDS.toMillis(1);

    /**
     * 失联节点的物理清理最多每分钟尝试一次，另留两秒抵消后端时间戳精度差异。
     * 两个间隔都不会延长服务发现所使用的节点租期。
     */
    private static final long CLEANUP_INTERVAL_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final long CLEANUP_GRACE_MILLIS = TimeUnit.SECONDS.toMillis(2);

    private final long ttlMillis;

    private volatile ServiceIndex index;
    private volatile boolean started;
    private boolean closed;
    private long nextCleanup;

    /**
     * 校验通用租期，具体后端在启动时再建立连接。
     *
     * @param namespace 节点使用的非空业务命名空间，不改变路径注册的键
     * @param ttlMillis 超过该毫秒数未续租则从候选列表中排除，必须为正数
     * @throws IllegalArgumentException 命名空间为空或租期非正数
     */
    protected AbstractRegistry(String namespace, long ttlMillis) {
        Assert.notBlank(namespace, "namespace 不能为空");
        Assert.isTrue(ttlMillis > 0, "ttlMillis 必须为正数");
        this.ttlMillis = ttlMillis;
    }

    /**
     * 当前命名空间的节点快照和独立停用策略。
     *
     * @param live 完整注册路径与节点 JSON 的映射
     * @param paused 被管理端停用的稳定节点编号
     */
    protected record Snapshot(Map<String, String> live, Set<String> paused) {
        /**
         * 允许不同子包的注册实现构造本轮快照，仅在刷新期间读取。
         *
         * @param live 当前后端的节点记录
         * @param paused 当前后端的停用编号集合
         */
        public Snapshot {
        }
    }

    /**
     * 初始化后端连接及必要的存储结构。
     *
     * @return 后端可用时为真，全局禁用数据库初始化时 JDBC 返回假
     */
    protected abstract boolean open();

    /**
     * 发布本次心跳，禁止在这里改动已有启停策略。
     *
     * @param node 已带有本次心跳时间的完整节点
     * @param value 节点序列化结果
     */
    protected abstract void publishNode(RegistryNode node, String value);

    /**
     * 读取同一命名空间的所有节点及策略。
     *
     * @return 用于构造路由索引的快照
     */
    protected abstract Snapshot nodeSnapshot();

    /**
     * 按稳定编号更新持久化的分发策略。
     *
     * @param nodeId 目标节点编号
     * @param enabled 真表示恢复，假表示暂停
     */
    protected abstract void changeEnabled(String nodeId, boolean enabled);

    /**
     * 存储需要主动回收时清理失联节点，原生管理临时实例的后端自行回收。
     *
     * @param before 早于此时间的心跳才可删除，单位毫秒
     */
    protected void reclaim(long before) {
    }

    /**
     * 注销本会话的临时记录并释放后端连接，保留持久化策略。
     */
    protected abstract void release();

    /**
     * 在调用线程探测后端，每次等待不超过一百毫秒。使用单调时钟计算剩余预算，
     * 被中断时恢复中断标志并结束等待。
     *
     * @param timeout 非空等待预算，零值或负值表示不限时
     * @throws RegistryException 已超过等待时间或等待线程被中断
     * @throws ArithmeticException 正等待时长超出纳秒计数范围
     */
    @Override
    public void connectUntilTimeout(Duration timeout) {
        long start = SystemClock.nanoTime();
        long nanos = timeout.isNegative() || timeout.isZero() ? Long.MAX_VALUE : timeout.toNanos();
        while (!isConnected()) {
            long remaining = nanos - (SystemClock.nanoTime() - start);
            if (remaining <= 0) {
                throw new RegistryException("等待注册中心连接超时，等待时限为 " + timeout);
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, CONNECTION_PROBE_INTERVAL_NANOS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RegistryException("等待注册中心连接时被中断", e);
            }
        }
    }

    /**
     * 从后端读取指定路径的当前状态。直接子节点查询会在返回的副本中排除深层路径。
     *
     * @param path 规范化后的注册路径
     * @return 以完整路径为键的独立可变映射，不应含空键或空值，无记录时返回空映射
     */
    protected abstract Map<String, String> snapshot(String path);

    /**
     * 过滤当前快照，仅返回指定路径下直接子节点的键值，不包含父路径本身或深层后代。
     *
     * @param path 父节点路径，不为空
     * @return 以节点完整路径为键的可变映射，无匹配节点时为空
     */
    @Override
    public Map<String, String> entries(String path) {
        String prefix = prefix(normalize(path));
        Map<String, String> values = snapshot(normalize(path));
        values.keySet().removeIf(key -> !key.startsWith(prefix)
                || key.length() == prefix.length() || key.indexOf(SP.SLASH, prefix.length()) >= 0);
        return values;
    }

    /**
     * 读取子节点名称，深层后代只保留相对于父路径的第一段。
     *
     * @param path 非空父节点路径
     * @return 按快照首次出现顺序去重的子节点名称，无子节点时为空集合
     */
    @Override
    public Collection<String> children(String path) {
        String prefix = prefix(normalize(path));
        Collection<String> children = new LinkedHashSet<>();
        for (String key : snapshot(normalize(path)).keySet()) {
            if (key.startsWith(prefix) && key.length() > prefix.length()) {
                String remainder = key.substring(prefix.length());
                int slash = remainder.indexOf(SP.SLASH);
                children.add(slash < 0 ? remainder : remainder.substring(0, slash));
            }
        }
        return children;
    }

    /**
     * 统一订阅路径的尾部分隔符，不改变根路径或路径内部的内容。
     *
     * @param path 待规范化的路径，不可为 null
     * @return 去除多余尾部分隔符的路径，根路径保留单个斜线
     * @throws NullPointerException 传入路径为 null
     */
    protected static String normalize(String path) {
        Objects.requireNonNull(path, "path");
        while (path.length() > SP.SLASH.length() && path.endsWith(SP.SLASH)) {
            path = path.substring(0, path.length() - SP.SLASH.length());
        }
        return path;
    }

    /**
     * 构造子路径前缀，避免把父节点名称相同开头的相邻节点误判为后代。
     *
     * @param path 已规范化的非空父节点路径
     * @return 以斜线结尾的父路径
     */
    protected static String prefix(String path) {
        return path.endsWith(SP.SLASH) ? path : path + SP.SLASH;
    }

    /**
     * 内置后端均不提供路径锁，支持互斥的实现可覆盖本方法。
     *
     * @param key 要锁定的记录路径，本实现不使用
     * @return 始终返回 false
     */
    @Override
    public boolean acquireLock(String key) {
        return false;
    }

    /**
     * 后端未实现路径锁时直接返回，不占用调用线程等待。
     *
     * @param key 要锁定的记录路径，本实现不使用
     * @param timeout 由具体后端定义的等待时间，本实现忽略
     * @return 始终返回 false
     */
    @Override
    public boolean acquireLock(String key, long timeout) {
        return false;
    }

    /**
     * 本实现不持有路径锁，无需释放后端资源。
     *
     * @param key 待释放的记录路径，本实现不使用
     * @return 始终返回 false
     */
    @Override
    public boolean releaseLock(String key) {
        return false;
    }

    /**
     * 首次启动时初始化注册后端并登记停机清理。禁止自动建表时保持未启动状态。
     *
     * @throws IllegalStateException 已关闭的实例再次启动
     * @throws RegistryException 注册后端无法初始化
     */
    @Override
    public synchronized void start() {
        Assert.state(!closed, "注册中心已经关闭");
        if (started) {
            return;
        }
        try {
            if (open()) {
                Shutdown.ACTIVE.add(this);
                started = true;
            }
        } catch (RuntimeException failure) {
            /*
             * Naming 连接成功后仍可能等待超时。回收已建立的连接和订阅线程，
             * 保留原始启动异常，调用者可修正配置后重新启动。
             */
            try {
                release();
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * 校验客户端能否接受写入和按名称发现。关闭后即使宿主数据源仍然正常，
     * 也不能让迟到的心跳再次写入已经清理过的临时注册记录。
     *
     * @throws IllegalStateException 客户端未启动或已经关闭
     */
    protected final void requireStarted() {
        Assert.state(started, "注册中心未启动或已经关闭");
    }

    /**
     * 用新的时间和全量服务快照续租。后端按会话或临时实例管理本次注册。
     *
     * @param node 当前进程发布的非空节点
     * @throws IllegalStateException 客户端未启动或已经关闭
     */
    @Override
    public synchronized void heartbeat(RegistryNode node) {
        requireStarted();
        Assert.notNull(node, "node 不能为空");
        RegistryNode current = new RegistryNode(
                node.getNodeId(), node.getHost(), node.getPort(),
                node.getServices(), node.getMetadata(), SystemClock.now(), true
        );
        publishNode(current, JacksonUtil.toJson(current));
        index = null;
    }

    /**
     * 按服务名查询有效节点。快照未过期时只读内存索引，多个线程竞争刷新时只查询一次。
     *
     * @param serviceName 非空服务名，精确匹配
     * @return 只读的可用节点列表，未注册、已过期或全部暂停时为空
     * @throws IllegalStateException 客户端未启动或已经关闭
     */
    @Override
    public List<RegistryNode> discover(String serviceName) {
        requireStarted();
        Assert.notBlank(serviceName, "serviceName 不能为空");
        ServiceIndex current = index;
        if (current == null || SystemClock.now() >= current.expiresAt()) {
            current = refresh(false);
        }
        return current.services().getOrDefault(serviceName, List.of());
    }

    /**
     * 管理端主动查询时读取后端最新状态，同时刷新本地服务索引。
     *
     * @return 全部租约有效的节点，包括被暂停的节点，按编号排序
     * @throws IllegalStateException 客户端未启动或已经关闭
     */
    @Override
    public List<RegistryNode> nodes() {
        return refresh(true).nodes();
    }

    /**
     * 读取所有节点和启停策略，以本次快照构造管理视图和服务视图。
     *
     * @param force 为真时跳过缓存，供控制台主动刷新
     * @return 最新的只读索引，过期时间不晚于最早到期的节点
     * @throws IllegalStateException 客户端未启动或已经关闭
     */
    private synchronized ServiceIndex refresh(boolean force) {
        requireStarted();
        if (!force && index != null && SystemClock.now() < index.expiresAt()) {
            return index;
        }
        Snapshot snapshots = nodeSnapshot();
        long now = SystemClock.now();
        long cacheMillis = Math.min(MAX_INDEX_LIFETIME_MILLIS, ttlMillis / INDEX_REFRESHES_PER_LEASE);
        long expiresAt = now + Math.max(MIN_INDEX_LIFETIME_MILLIS, cacheMillis);
        Map<String, RegistryNode> nodes = new TreeMap<>();
        boolean expired = false;
        for (Map.Entry<String, String> entry : snapshots.live().entrySet()) {
            try {
                RegistryNode node = JacksonUtil.toObject(entry.getValue(), RegistryNode.class);
                if (node.getHeartbeatTime() <= now - ttlMillis) {
                    expired = true;
                    continue;
                }
                /*
                 * 滚动重启期间同一编号可能有两条会话记录。保留心跳更新的一条，
                 * 不按服务分别合并，避免向新版本派发已移除的服务。
                 */
                nodes.merge(node.getNodeId(), node,
                        (old, next) -> old.getHeartbeatTime() > next.getHeartbeatTime() ? old : next);
            } catch (RuntimeException e) {
                /*
                 * 解析异常可能包含心跳原文。元数据可携带会话凭证，只记录定位用的路径和类型。
                 */
                log.warn("跳过无法解析的注册记录，路径 {}，异常类型 {}", entry.getKey(), e.getClass().getSimpleName());
            }
        }
        Map<String, List<RegistryNode>> services = new HashMap<>();
        Set<String> paused = snapshots.paused();
        for (Map.Entry<String, RegistryNode> entry : nodes.entrySet()) {
            RegistryNode node = entry.getValue();
            expiresAt = Math.min(expiresAt, node.getHeartbeatTime() + ttlMillis);
            if (paused.contains(node.getNodeId())) {
                entry.setValue(new RegistryNode(
                        node.getNodeId(), node.getHost(), node.getPort(),
                        node.getServices(), node.getMetadata(), node.getHeartbeatTime(), false
                ));
                continue;
            }
            for (String name : node.getServices()) {
                services.computeIfAbsent(name, ignored -> new ArrayList<>()).add(node);
            }
        }
        services.replaceAll((name, matches) -> List.copyOf(matches));
        /*
         * 节点失联后立即从路由移除。物理删除留出方言时间精度差异的余量，
         * 仅在发现过期记录时按分钟限频清理，回收失败不影响本轮发现。
         */
        if (expired && now >= nextCleanup) {
            nextCleanup = now + CLEANUP_INTERVAL_MILLIS;
            try {
                reclaim(now - ttlMillis - CLEANUP_GRACE_MILLIS);
            } catch (RuntimeException e) {
                log.warn("清理过期注册记录失败", e);
            }
        }
        index = new ServiceIndex(expiresAt, List.copyOf(nodes.values()), Map.copyOf(services));
        return index;
    }

    /**
     * 以节点编号独立保存禁用标识。后续心跳、离线或重启不会冲掉管理决定。
     *
     * @param nodeId 非空节点编号，Nacos 首次停用时需要节点在线
     * @param enabled 为真时删除停用标识，为假时持久保存标识
     * @throws IllegalStateException 客户端未启动或已经关闭
     */
    @Override
    public synchronized void setEnabled(String nodeId, boolean enabled) {
        requireStarted();
        Assert.notBlank(nodeId, "nodeId 不能为空");
        changeEnabled(nodeId, enabled);
        index = null;
    }

    /**
     * 阻止新的心跳和快照刷新，释放停机引用，并只回收自身登记的临时节点。
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (started) {
            started = false;
            index = null;
            Shutdown.ACTIVE.remove(this);
        }
        release();
    }

    /**
     * 同时发布的只读索引，路由线程无需单独锁定节点和服务集合。
     *
     * @param expiresAt 缓存失效时间，单位毫秒
     * @param nodes 所有在线节点
     * @param services 按服务名称分组的可用节点
     */
    private record ServiceIndex(
            long expiresAt,
            List<RegistryNode> nodes,
            Map<String, List<RegistryNode>> services
    ) {
    }

    /**
     * 首个客户端成功启动后才注册一次共享停机钩子。
     * 容器正常关闭时移除强引用，避免在同一 JVM 反复启动时持有失效的数据源。
     */
    private static final class Shutdown {
        /**
         * 各注册后端共用的停机线程名称，便于定位退出期间的资源释放。
         */
        private static final String HOOK_NAME = "e4j-registry-shutdown";
        private static final Set<AbstractRegistry> ACTIVE = ConcurrentHashMap.newKeySet();

        static {
            Easy4jThreads.addShutdownHook(() -> ACTIVE.forEach(client -> {
                try {
                    client.close();
                } catch (RuntimeException failure) {
                    log.warn("关闭注册客户端失败", failure);
                }
            }), HOOK_NAME);
        }
    }
}
