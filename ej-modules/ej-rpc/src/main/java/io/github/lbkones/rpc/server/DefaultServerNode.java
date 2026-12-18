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
import io.github.lbkones.pure.text.SP;
import java.util.Objects;
import io.github.lbkones.registry.Event;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.text.StrUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.enums.LbType;
import io.github.lbkones.registry.RegisterInfoType;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.registry.RegistrySnapshot;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import io.github.lbkones.rpc.heart.NodeHeartbeatInfo;
import io.github.lbkones.rpc.heart.NodeHeartbeatManager;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.SubscribeListener;
import io.github.lbkones.rpc.serializable.ISerializable;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import io.github.lbkones.rpc.utils.Host;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 管理服务节点的发现、负载均衡和心跳注册。
 * 发现缓存由注册中心事件失效，路由前再检查节点心跳和协议能力。已上报的节点会在对应监听器关闭时注销。
 */
@Slf4j
public class DefaultServerNode implements ServerNode {
    /**
     * 服务发现和轮询相关缓存各自保留的最大条目数。
     */
    private static final int DISCOVERY_CACHE_LIMIT = 10_000;
    /**
     * 服务快照写入后的有效秒数。
     */
    private static final int SNAPSHOT_TTL_SECONDS = 30;
    /**
     * 长期无请求的服务在此分钟数后清除轮询状态。
     */
    private static final int ROUTING_IDLE_MINUTES = 30;
    /**
     * 候选为空时允许主动补读的最短间隔秒数。
     */
    private static final int EMPTY_READ_INTERVAL_SECONDS = 1;
    /**
     * 空快照主动补读在诊断信息中的来源标记。
     */
    private static final String EMPTY_READ_SOURCE = "EMPTY_READ";
    /**
     * 普通注册库读取在诊断信息中的来源标记。
     */
    private static final String READ_SOURCE = "READ";
    /**
     * 服务心跳任务线程名前缀。
     */
    private static final String HEARTBEAT_THREAD_PREFIX = "e4j-rpc-heartbeat-";

    /**
     * 当前应用共享的发现和注册入口。
     */
    public static final DefaultServerNode INSTANCE = new DefaultServerNode();

    /**
     * 最近成功加载的服务快照，有效期为 30 秒。
     */
    private final Cache<String, List<Node>> hosts = Caffeine.newBuilder()
            .maximumSize(DISCOVERY_CACHE_LIMIT)
            .expireAfterWrite(SNAPSHOT_TTL_SECONDS, TimeUnit.SECONDS).build();
    /**
     * 按服务及协议缓存轮询游标。
     */
    private final Cache<String, AtomicInteger> cursors = Caffeine.newBuilder()
            .maximumSize(DISCOVERY_CACHE_LIMIT)
            .expireAfterAccess(ROUTING_IDLE_MINUTES, TimeUnit.MINUTES).build();
    /**
     * 按服务及协议维护加权调度状态。
     */
    private final Cache<String, WeightedRoundRobinScheduler> schedulers = Caffeine.newBuilder()
            .maximumSize(DISCOVERY_CACHE_LIMIT)
            .expireAfterAccess(ROUTING_IDLE_MINUTES, TimeUnit.MINUTES).build();
    /**
     * 空候选服务最多每秒主动补读一次 JDBC。
     */
    private final Cache<String, Boolean> emptyReads = Caffeine.newBuilder()
            .maximumSize(DISCOVERY_CACHE_LIMIT)
            .expireAfterWrite(EMPTY_READ_INTERVAL_SECONDS, TimeUnit.SECONDS).build();

    /**
     * 每个服务路径只安装一次后台快照监听。
     */
    private final Map<String, Consumer<RegistrySnapshot>> snapshotListeners = new ConcurrentHashMap<>();

    /**
     * 缓存刷新与注册中心事件使用不同入口，避免请求同步补读。
     */
    private final SubscribeListener nodeChanged = this::logNodeChange;
    /**
     * 按服务端进程维护正在进行的服务心跳任务。
     */
    private final Map<NodeHeartbeatManager, Map<String, Registration>> registrations = new HashMap<>();

    private DefaultServerNode() {
    }

    /**
     * 列出服务的健康实例，不限制协议。
     */
    @Override
    public List<Node> getNodesByServerName(String serverName) {
        E4jRpcConfig config = IntegratedFactory.getConfig();
        return availableNodes(serverName, config, null);
    }

    /**
     * 按协议筛选健康实例。
     */
    public List<Node> availableNodes(String serverName, E4jRpcConfig config, String protocol) {
        return availableNodes(serverName, config, protocol, null, null);
    }

    /**
     * 按服务版本、协议、序列化能力以及心跳过滤候选节点。
     */
    public List<Node> availableNodes(String serverName, E4jRpcConfig config, String protocol,
                                     String version, SerializableType serialization) {
        if (StrUtil.isBlank(serverName) || config.getRegisterType() == RegisterType.NONE) {
            return Collections.emptyList();
        }
        Registry registry = IntegratedFactory.getRegistry(config);
        String path = RegisterInfoType.NODE.wrap(serverName, null);
        List<Node> nodes = hosts.get(path, ignored -> loadNodes(registry, path));
        return nodes.stream().filter(node -> node.isEnabled(config))
                .filter(node -> version == null || node.supportsCall(protocol, version, serialization))
                .filter(node -> protocol == null || node.supports(protocol))
                .collect(Collectors.toList());
    }

    /**
     * JDBC 暂无候选时限频补读，其他请求继续由后台轮询及推送更新。
     */
    public List<Node> reloadEmptyJdbcService(String service, E4jRpcConfig config, String protocol,
                                             String version, SerializableType serialization) {
        if (config.getRegisterType() != RegisterType.JDBC) {
            return Collections.emptyList();
        }
        String path = RegisterInfoType.NODE.wrap(service, null);
        if (emptyReads.asMap().putIfAbsent(path, Boolean.TRUE) != null) {
            return Collections.emptyList();
        }
        try {
            Registry registry = IntegratedFactory.getRegistry(config);
            hosts.asMap().compute(path, (key, old) -> loadNodes(key, registry.entries(key),
                    registry.getClass().getSimpleName(), EMPTY_READ_SOURCE));
            return availableNodes(service, config, protocol, version, serialization);
        } catch (RuntimeException e) {
            log.warn("loadNodes path={} backend=JdbcRegistry source=EMPTY_READ result=failed", path, e);
            return Collections.emptyList();
        }
    }

    /**
     * 首次读取服务路径时订阅变更，并把注册值中的心跳信息关联到实例地址。旧节点缺少协议字段时由 Node 按 Easy4j 处理。
     */
    private List<Node> loadNodes(Registry registry, String path) {
        String backend = registry.getClass().getSimpleName();
        Consumer<RegistrySnapshot> snapshot = snapshotListeners.computeIfAbsent(path, key ->
                update -> hosts.put(key, loadNodes(key, update.values(), backend, update.source().name())));
        registry.subscribe(path, nodeChanged);
        registry.subscribeSnapshot(path, snapshot);
        try {
            return loadNodes(path, registry.entries(path), backend, READ_SOURCE);
        } catch (RuntimeException e) {
            log.warn("loadNodes path={} backend={} source=READ result=failed", path, backend, e);
            throw e;
        }
    }

    /**
     * 将注册快照转换为地址有序的节点列表，并记录每次加载。
     */
    private List<Node> loadNodes(String path, Map<String, String> entries, String backend, String source) {
        long started = System.nanoTime();
        List<Node> nodes = new ArrayList<>();
        ISerializable json = SerializableFactory.getJackson();
        entries.forEach((key, value) -> {
            try {
                Host host = new Host(key.substring(path.length() + 1));
                Node node = new Node(host, true);
                if (StrUtil.isNotBlank(value)) {
                    node.setNodeHeartbeatInfo(json.deserializable(value.getBytes(StandardCharsets.UTF_8), NodeHeartbeatInfo.class));
                }
                nodes.add(node);
            } catch (RuntimeException e) {
                log.warn("Cannot read RPC node {}", key, e);
            }
        });
        nodes.sort(Comparator.comparing(node -> node.getHost().getAddress()));
        List<Node> previous = hosts.getIfPresent(path);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        if (previous == null || !sameMembers(previous, nodes)) {
            log.info("loadNodes path={} backend={} source={} count={} elapsedMs={}",
                    path, backend, source, nodes.size(), elapsed);
        } else {
            log.debug("loadNodes path={} backend={} source={} count={} elapsedMs={}",
                    path, backend, source, nodes.size(), elapsed);
        }
        return List.copyOf(nodes);
    }

    /**
     * 判断成员地址及协议能力是否一致，忽略上报时间变化。
     */
    private boolean sameMembers(List<Node> previous, List<Node> current) {
        if (previous.size() != current.size()) {
            return false;
        }
        for (int i = 0; i < previous.size(); i++) {
            Node before = previous.get(i);
            Node after = current.get(i);
            if (!before.getHost().equals(after.getHost())
                    || !sameCapabilities(before.getNodeHeartbeatInfo(), after.getNodeHeartbeatInfo())) {
                return false;
            }
        }
        return true;
    }

    /**
     * 比较影响调用匹配的节点能力。
     */
    private boolean sameCapabilities(NodeHeartbeatInfo before, NodeHeartbeatInfo after) {
        if (before == null || after == null) {
            return before == after;
        }
        return before.isDisabled() == after.isDisabled()
                && Objects.equals(before.getVersions(), after.getVersions())
                && Objects.equals(before.getProtocols(), after.getProtocols())
                && Objects.equals(before.getSerializations(), after.getSerializations());
    }

    /**
     * 记录订阅变更，常规节点更新使用调试级别。
     */
    private void logNodeChange(Event event) {
        if (event.type() == Event.Type.UPDATE) {
            log.debug("RPC node subscription type={} service={} instance={}", event.type(), event.key(), event.path());
        } else {
            log.info("RPC node subscription type={} service={} instance={}", event.type(), event.key(), event.path());
        }
    }

    /**
     * 按地址使相关服务快照失效。
     */
    @Override
    public void invalidHost(Host host) {
        hosts.asMap().forEach((path, nodes) -> {
            if (nodes.stream().anyMatch(node -> host.equals(node.getHost()))) {
                hosts.invalidate(path);
            }
        });
    }

    /**
     * 按全局协议和指定算法选取实例。
     */
    @Override
    public Node selectNodeByServerName(String serverName, LbType lbType) {
        E4jRpcConfig config = IntegratedFactory.getConfig();
        return selectNodeByServerName(serverName, lbType, config, config.getClient().getProtocol());
    }

    /**
     * 按指定协议和算法选取实例。
     */
    public Node selectNodeByServerName(String serverName, LbType lbType, E4jRpcConfig config, String protocol) {
        List<Node> nodes = availableNodes(serverName, config, RpcProtocols.normalize(protocol));
        return select(serverName, lbType, config, protocol, nodes);
    }

    /**
     * 从调用方已过滤的候选列表中执行既有治理和负载均衡策略。
     */
    public Node select(String serverName, LbType lbType, E4jRpcConfig config, String protocol, List<Node> nodes) {
        if (nodes.isEmpty()) {
            return null;
        }
        String key = serverName + SP.SLASH + protocol;
        /*
         * 全服务策略会写入每个实例，选址时取第一个可用实例的治理配置。
         */
        String configured = IntegratedFactory.getServiceManagement(serverName, nodes.get(0).getHost(), config)
                .getLbType();
        switch (StrUtil.isBlank(configured) ? lbType : LbType.of(configured)) {
            case WEIGHT_ROUND_BING:
            case PERFORMANCE_BASED:
                WeightedRoundRobinScheduler scheduler = schedulers.get(key, ignored -> new WeightedRoundRobinScheduler(nodes));
                return scheduler.select(nodes);
            case LEAST_CONNECTIONS:
                return Collections.min(nodes, Comparator.comparingInt(node -> node.getNodeHeartbeatInfo() == null
                        ? 0 : node.getNodeHeartbeatInfo().getConn()));
            case RANDOM:
                return nodes.get(ThreadLocalRandom.current().nextInt(nodes.size()));
            case ROUND_ROBIN:
            default:
                int cursor = cursors.get(key, ignored -> new AtomicInteger()).getAndIncrement();
                return nodes.get(Math.floorMod(cursor, nodes.size()));
        }
    }

    /**
     * 使用全局配置安排服务心跳。
     */
    @Override
    public void registry(NodeHeartbeatManager heartbeat, String serviceName) {
        registry(heartbeat, serviceName, IntegratedFactory.getConfig());
    }

    /**
     * 为指定服务端和服务名安排唯一的心跳任务。
     */
    public synchronized void registry(NodeHeartbeatManager heartbeat, String serviceName, E4jRpcConfig config) {
        if (heartbeat == null || StrUtil.isBlank(serviceName) || config.getRegisterType() == RegisterType.NONE) {
            return;
        }
        Registry registry = IntegratedFactory.getRegistry(config);
        Map<String, Registration> services = registrations.computeIfAbsent(heartbeat, ignored -> new HashMap<>());
        services.computeIfAbsent(serviceName, ignored -> new Registration(registry, heartbeat, serviceName, config));
    }

    /**
     * 停止指定服务端的所有心跳并删除注册记录。
     */
    public synchronized void unRegistry(NodeHeartbeatManager heartbeat) {
        Map<String, Registration> services = registrations.remove(heartbeat);
        if (services != null) {
            services.values().forEach(Registration::close);
        }
    }

    /**
     * 停止进程的全部注册并清理发现缓存。
     */
    @Override
    public synchronized void unRegistry() {
        new ArrayList<>(registrations.keySet()).forEach(this::unRegistry);
        clearDiscovery();
    }

    /**
     * 清理当前注册中心生成的缓存和调度状态。
     */
    public void clearDiscovery() {
        snapshotListeners.clear();
        emptyReads.invalidateAll();
        hosts.invalidateAll();
        cursors.invalidateAll();
        schedulers.invalidateAll();
    }

    /**
     * 维护单个服务实例的心跳及关闭行为。
     */
    private static final class Registration {
        /**
         * 保存该服务心跳记录的注册中心。
         */
        private final Registry registry;
        /**
         * 按固定间隔调度该服务的心跳。
         */
        private final ScheduledExecutorService executor;
        /**
         * 上一次成功上报的完整记录路径。
         */
        private String key;
        /**
         * 关闭后禁止在任务晚到时重新注册实例。
         */
        private boolean closed;

        /**
         * 立即尝试首次上报，然后启动定时任务。
         */
        Registration(Registry registry, NodeHeartbeatManager heartbeat, String service, E4jRpcConfig config) {
            this.registry = registry;
            executor = Easy4jThreads.newSingleThreadScheduledExecutor(
                    HEARTBEAT_THREAD_PREFIX, new NamedThreadFactory(HEARTBEAT_THREAD_PREFIX, true));
            // 端口已就绪，先尝试写入注册中心，再调度周期心跳。
            report(heartbeat, service);
            long period = config.getServer().getHeartInfoReportFixRateMilli();
            executor.scheduleWithFixedDelay(() -> report(heartbeat, service), period, period, TimeUnit.MILLISECONDS);
        }

        /**
         * 生成新心跳并写入注册中心，失败后等待下次补报。
         */
        private synchronized void report(NodeHeartbeatManager heartbeat, String service) {
            if (closed) {
                return;
            }
            try {
                NodeHeartbeatInfo info = heartbeat.buildHeart(service);
                String path = RegisterInfoType.NODE.wrap(service, new Host(info.getHost(), info.getPort()));
                byte[] value = SerializableFactory.getJackson().serializable(info);
                registry.put(path, new String(value, StandardCharsets.UTF_8), true);
                key = path;
            } catch (RuntimeException e) {
                log.warn("Cannot report RPC heartbeat for {}", service, e);
            }
        }

        /**
         * 停止心跳并删除已成功写入的记录。
         */
        private synchronized void close() {
            closed = true;
            executor.shutdownNow();
            if (key != null) {
                try {
                    registry.delete(key);
                } catch (RuntimeException e) {
                    log.warn("Cannot remove RPC node {}", key, e);
                }
            }
        }
    }
}
