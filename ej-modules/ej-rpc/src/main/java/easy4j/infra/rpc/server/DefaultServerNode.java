package easy4j.infra.rpc.server;

import cn.hutool.core.thread.NamedThreadFactory;
import cn.hutool.core.util.StrUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.enums.LbType;
import easy4j.infra.rpc.enums.RegisterInfoType;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.heart.NodeHeartbeatInfo;
import easy4j.infra.rpc.heart.NodeHeartbeatManager;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.protocol.RpcProtocols;
import easy4j.infra.rpc.registry.Registry;
import easy4j.infra.rpc.registry.RegistryFactory;
import easy4j.infra.rpc.registry.ServiceControl;
import easy4j.infra.rpc.registry.SubscribeListener;
import easy4j.infra.rpc.registry.jdbc.ServiceManagement;
import easy4j.infra.rpc.serializable.ISerializable;
import easy4j.infra.rpc.serializable.SerializableFactory;
import easy4j.infra.rpc.utils.Host;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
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
    public static final DefaultServerNode INSTANCE = new DefaultServerNode();

    private final Cache<String, List<Node>> hosts = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterWrite(30, TimeUnit.SECONDS).build();
    private final Cache<String, AtomicInteger> cursors = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterAccess(30, TimeUnit.MINUTES).build();
    private final Cache<String, WeightedRoundRobinScheduler> schedulers = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterAccess(30, TimeUnit.MINUTES).build();
    private final SubscribeListener nodeChanged = event -> hosts.invalidate(event.key());
    private final Map<NodeHeartbeatManager, Map<String, Registration>> registrations = new HashMap<>();

    private DefaultServerNode() {
    }

    @Override
    public List<Node> getNodesByServerName(String serverName) {
        E4jRpcConfig config = IntegratedFactory.getConfig();
        return availableNodes(serverName, config, null);
    }

    public List<Node> availableNodes(String serverName, E4jRpcConfig config, String protocol) {
        if (StrUtil.isBlank(serverName) || config.getRegisterType() == RegisterType.NONE) {
            return Collections.emptyList();
        }
        Registry registry = RegistryFactory.get(config);
        String path = RegisterInfoType.NODE.wrap(serverName, null);
        List<Node> nodes = hosts.get(path, ignored -> loadNodes(registry, path));
        return nodes.stream().filter(node -> node.isEnabled(config))
                .filter(node -> protocol == null || node.supports(protocol))
                .collect(Collectors.toList());
    }

    /**
     * 首次读取服务路径时订阅变更，并把注册值中的心跳信息关联到实例地址。旧节点缺少协议字段时由 Node 按 Easy4j 处理。
     */
    private List<Node> loadNodes(Registry registry, String path) {
        registry.subscribe(path, nodeChanged);
        List<Node> nodes = new ArrayList<>();
        ISerializable json = SerializableFactory.getJackson();
        registry.entries(path).forEach((key, value) -> {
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
        return nodes;
    }

    @Override
    public void invalidHost(Host host) {
        hosts.asMap().forEach((path, nodes) -> {
            if (nodes.stream().anyMatch(node -> host.equals(node.getHost()))) {
                hosts.invalidate(path);
            }
        });
    }

    @Override
    public Node selectNodeByServerName(String serverName, LbType lbType) {
        E4jRpcConfig config = IntegratedFactory.getConfig();
        return selectNodeByServerName(serverName, lbType, config, config.getClient().getProtocol());
    }

    public Node selectNodeByServerName(String serverName, LbType lbType, E4jRpcConfig config, String protocol) {
        List<Node> nodes = availableNodes(serverName, config, RpcProtocols.normalize(protocol));
        if (nodes.isEmpty()) {
            return null;
        }
        String key = serverName + "/" + protocol;
        // A service-wide governance update writes the same policy to each instance.
        String configured = ServiceControl.INSTANCE
                .lookup(serverName, nodes.get(0).getHost(), config)
                .map(ServiceManagement::getLbType).orElse(null);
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

    @Override
    public void registry(NodeHeartbeatManager heartbeat, String serviceName) {
        registry(heartbeat, serviceName, IntegratedFactory.getConfig());
    }

    public synchronized void registry(NodeHeartbeatManager heartbeat, String serviceName, E4jRpcConfig config) {
        if (heartbeat == null || StrUtil.isBlank(serviceName) || config.getRegisterType() == RegisterType.NONE) {
            return;
        }
        Registry registry = RegistryFactory.get(config);
        Map<String, Registration> services = registrations.computeIfAbsent(heartbeat, ignored -> new HashMap<>());
        services.computeIfAbsent(serviceName, ignored -> new Registration(registry, heartbeat, serviceName, config));
    }

    public synchronized void unRegistry(NodeHeartbeatManager heartbeat) {
        Map<String, Registration> services = registrations.remove(heartbeat);
        if (services != null) {
            services.values().forEach(Registration::close);
        }
    }

    @Override
    public synchronized void unRegistry() {
        new ArrayList<>(registrations.keySet()).forEach(this::unRegistry);
        clearDiscovery();
    }

    public void clearDiscovery() {
        hosts.invalidateAll();
        cursors.invalidateAll();
        schedulers.invalidateAll();
    }

    private static final class Registration {
        private final Registry registry;
        private final ScheduledExecutorService executor;
        private String key;
        private boolean closed;

        Registration(Registry registry, NodeHeartbeatManager heartbeat, String service, E4jRpcConfig config) {
            this.registry = registry;
            executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("e4j-rpc-heartbeat-", true));
            executor.scheduleWithFixedDelay(() -> report(heartbeat, service), 0,
                    config.getServer().getHeartInfoReportFixRateMilli(), TimeUnit.MILLISECONDS);
        }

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
