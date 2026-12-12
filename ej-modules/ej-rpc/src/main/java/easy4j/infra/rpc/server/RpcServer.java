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
package easy4j.infra.rpc.server;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import easy4j.infra.rpc.server.serverhandlers.EchoServerHandler;
import easy4j.infra.rpc.enums.FrameType;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.config.NettyBootStrap;
import easy4j.infra.rpc.domain.RpcCallMetadata;
import easy4j.infra.rpc.utils.RpcShutdown;
import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.domain.Transport;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.enums.RpcResponseStatus;
import easy4j.infra.rpc.exception.RpcException;
import easy4j.infra.rpc.heart.NodeHeartbeatInfo;
import easy4j.infra.rpc.monitor.RpcObserver;
import easy4j.infra.rpc.utils.Host;
import easy4j.infra.rpc.heart.NettyHeartbeatHandler;
import easy4j.infra.rpc.heart.NodeHeartbeatManager;
import easy4j.infra.rpc.protocol.ProtocolDetector;
import easy4j.infra.rpc.protocol.RpcProtocol;
import easy4j.infra.rpc.protocol.RpcProtocols;
import easy4j.infra.rpc.registry.RegistryFactory;
import easy4j.infra.rpc.server.handlers.ChannelCountHandler;
import easy4j.infra.rpc.server.handlers.RpcServerHandler;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.handler.timeout.ReadTimeoutHandler;
import lombok.Getter;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 管理 RPC 端口、协议分流、调用执行线程池和节点上报。
 * 用 bind 启动监听并取得实际端口；用 start 启动后阻塞等待监听结束。服务端关闭时停止上报、注销节点并释放连接和线程资源。
 */
@Getter
public class RpcServer extends NettyBootStrap implements AutoCloseable {
    /**
     * 兼容历史接口使用的服务启动时间。
     */
    @Getter
    private static volatile long startTime;
    /**
     * 服务端传输、注册与治理配置。
     */
    public final E4jRpcConfig serverConfig;
    /**
     * 组装 Netty RPC 监听器。
     */
    public final ServerBootstrap bootstrap = new ServerBootstrap();
    /**
     * Easy4j 二进制请求处理器。
     */
    public final RpcServerHandler rpcServerHandler = new RpcServerHandler(this);
    /**
     * 处理远程连接的协议心跳。
     */
    public final NettyHeartbeatHandler nettyHeartbeatHandler = new NettyHeartbeatHandler(true);
    /**
     * 统计各监听端口的连接数。
     */
    public final ChannelCountHandler channelCountHandler = new ChannelCountHandler();

    /**
     * 按服务和版本记录导出的契约，供探活、发现和进程内分发使用。
     */
    private final Map<String, Map<String, Set<String>>> contracts = new ConcurrentHashMap<>();

    /**
     * 已导出的方法和目标实例。
     */
    private final Map<List<String>, ExportedMethod> exports = new ConcurrentHashMap<>();
    /**
     * 需要向注册中心上报心跳的服务名。
     */
    private final Set<String> services = new HashSet<>();
    /**
     * 监听连接的 Netty 线程组。
     */
    private EventLoopGroup bossGroup;
    /**
     * 处理连接事件和网络 I/O 的线程组。
     */
    private EventLoopGroup workerGroup;
    /**
     * 执行业务 RPC 调用的工作线程池。
     */
    private ExecutorService executorService;
    /**
     * 当前绑定的监听通道。
     */
    private Channel listener;
    /**
     * 为当前监听器生成服务实例心跳。
     */
    private NodeHeartbeatManager heartbeat;
    /**
     * 已绑定的实际端口，未监听时为零。
     */
    private int boundPort;

    /**
     * 当前绑定的监控实例身份及注销动作。身份在监听端口发布后跨线程读取。
     */
    private volatile String monitorInstance;
    private Runnable removeMonitorInstance = () -> {};

    /**
     * 创建服务端并保存配置，绑定由调用方启动。
     */
    public RpcServer(E4jRpcConfig serverConfig) {
        super(false);
        this.serverConfig = serverConfig;
    }

    /**
     * 在绑定监听端口前导出指定契约。普通 RPC 调用使用服务名、契约类名、方法名及参数类型列表定位方法。
     */
    public synchronized <T> void export(String serviceName, Class<T> api, T target) {
        export(serviceName, RpcCallMetadata.DEFAULT_VERSION, api, target);
    }

    /**
     * 导出指定版本的服务契约，绑定端口前完成。
     */
    public synchronized <T> void export(String serviceName, String version, Class<T> api, T target) {
        if (listener != null) {
            throw new IllegalStateException("Export RPC services before binding the server");
        }
        if (StrUtil.isBlank(serviceName) || serviceName.contains("/") || !api.isInstance(target)) {
            throw new IllegalArgumentException("RPC export requires a service name and an instance of " + api.getName());
        }
        services.add(serviceName);
        exportMethods(serviceName, RpcCallMetadata.normalizeVersion(version), api, target);
    }

    /**
     * 递归导出接口方法，并记录父接口可用的版本。
     */
    private void exportMethods(String serviceName, String version, Class<?> api, Object target) {
        contracts.computeIfAbsent(serviceName, ignored -> new ConcurrentHashMap<>())
                .computeIfAbsent(version, ignored -> ConcurrentHashMap.newKeySet()).add(api.getName());
        for (Method method : api.getMethods()) {
            if (method.getDeclaringClass() == Object.class || Modifier.isStatic(method.getModifiers())
                    || method.isBridge() || method.isSynthetic()) {
                continue;
            }
            String[] types = Arrays.stream(method.getParameterTypes()).map(Class::getName).toArray(String[]::new);
            List<String> key = methodKey(serviceName, version, api.getName(), method.getName(), types);
            ExportedMethod previous = exports.putIfAbsent(key, new ExportedMethod(method, target));
            if (previous != null && previous.target != target) {
                throw new RpcException("Duplicate RPC export: " + key);
            }
        }
        for (Class<?> parent : api.getInterfaces()) {
            exportMethods(serviceName, version, parent, target);
        }
    }

    /**
     * 构造服务、版本、接口、方法与参数类型完全匹配的分发键。
     */
    private static List<String> methodKey(String service, String version, String api, String method, String[] types) {
        String[] key = new String[4 + types.length];
        key[0] = service;
        key[1] = version;
        key[2] = api;
        key[3] = method;
        System.arraycopy(types, 0, key, 4, types.length);
        return Arrays.asList(key);
    }

    /**
     * HTTP 继续限制自定义处理器，框架探活使用受控入口。
     */
    public RpcResponse invokeHttp(RpcRequest request, Transport transport) {
        if (request.matchHandler(RpcCallMetadata.ECHO)) {
            return invokeEcho(request, transport);
        }
        if (request.mayBeHandler()) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.UNSUPPORTED_OPERATION);
        }
        return invokeExported(request, transport, true, RpcObserver.Kind.SERVER);
    }

    /**
     * 按实际解码方式分发二进制请求，保留 JSON 泛型转换。
     */
    public RpcResponse invokeEasy4j(RpcRequest request, Transport transport, boolean json) {
        if (request.matchHandler(RpcCallMetadata.ECHO)) {
            return invokeEcho(request, transport);
        }
        if (request.mayBeHandler()) {
            return new RpcServerWrapper(new ServerMethodInvoke(request, transport))
                    .invoke().setMsgId(transport.getMsgId());
        }
        return invokeExported(request, transport, json, RpcObserver.Kind.SERVER);
    }

    /**
     * 通过同一导出目录及服务端过滤链执行本地调用。
     */
    public RpcResponse invokeLocal(RpcRequest request) {
        Transport transport = Transport.of(FrameType.CALL_REQUEST);
        return request.matchHandler(RpcCallMetadata.ECHO) ? invokeEcho(request, transport)
                : invokeExported(request, transport, false, RpcObserver.Kind.LOCAL_SERVER);
    }

    /**
     * 判断当前应用是否精确导出该版本的接口。
     */
    public boolean exports(String service, String version, Class<?> api) {
        return contracts.getOrDefault(service, Map.of()).getOrDefault(version, Set.of()).contains(api.getName());
    }

    /**
     * 查询能唯一匹配的本地服务名，优先使用导出的应用名。
     */
    public String localService(Class<?> api, String version) {
        String application = serverConfig.getServer().getServerName();
        if (application != null && exports(application, version, api)) {
            return application;
        }
        List<String> services = contracts.keySet().stream().filter(service -> exports(service, version, api)).limit(2).toList();
        return services.size() == 1 ? services.get(0) : null;
    }

    /**
     * 判断服务名是否已注册在当前导出目录。
     */
    public boolean hasService(String service) {
        return service != null && (contracts.containsKey(service)
                || service.equals(serverConfig.getServer().getServerName()));
    }

    /**
     * 返回服务已导出的版本，框架应用名至少有默认版本。
     */
    public Set<String> versions(String service) {
        Map<String, Set<String>> versions = contracts.get(service);
        return versions == null ? Set.of(RpcCallMetadata.DEFAULT_VERSION) : Set.copyOf(versions.keySet());
    }

    /**
     * 内置处理器优先于用户 SPI，且与普通请求共用服务端过滤链。
     */
    private RpcResponse invokeEcho(RpcRequest request, Transport transport) {
        return new RpcServerWrapper(new ServerMethodInvoke(request, transport),
                new EchoServerHandler(this)).invoke()
                .setMsgId(transport.getMsgId());
    }

    /**
     * 使用导出目录解析目标，记录已知服务的完成状态及服务端处理耗时。
     *
     * @param request 已解码的调用请求
     * @param transport 本次传输及响应关联信息
     * @param json 是否按接口签名转换 JSON 泛型参数
     * @param kind 网络或进程内的服务端口径
     * @return 服务端响应，包括版本或方法匹配失败
     */
    private RpcResponse invokeExported(RpcRequest request, Transport transport, boolean json, RpcObserver.Kind kind) {
        String service = StrUtil.blankToDefault(request.getServiceName(), serverConfig.getServer().getServerName());
        if (serverConfig.getObserver() == RpcObserver.NONE) {
            return dispatchExported(request, transport, json, service);
        }
        String observedService = service != null && hasService(service) ? service : null;
        return RpcObserver.measure(serverConfig.getObserver(), request, observedService, monitorInstance, kind,
                () -> dispatchExported(request, transport, json, service));
    }

    /**
     * 校验服务版本及签名，匹配成功后交给服务端过滤链执行。
     *
     * @param request 已解码的调用请求
     * @param transport 本次传输及响应关联信息
     * @param json 是否执行 JSON 泛型转换
     * @param service 已补齐默认值的目标服务名
     * @return 服务端响应
     */
    private RpcResponse dispatchExported(RpcRequest request, Transport transport, boolean json, String service) {
        String version = RpcCallMetadata.version(request);
        if (service != null && contracts.containsKey(service) && !versions(service).contains(version)) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.SERVICE_VERSION_NOT_FOUND,
                    "RPC service " + service + " does not export version " + version);
        }
        String[] parameterTypes = request.getParameterTypes();
        ExportedMethod exported = parameterTypes == null ? null
                : exports.get(methodKey(service, version, request.getInterfaceIdentify(), request.getMethodName(), parameterTypes));
        if (exported == null) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.RESOURCE_NOT_FOUND);
        }
        ServerMethodInvoke invocation = new ServerMethodInvoke(request, transport, exported.method, exported.target, json);
        return new RpcServerWrapper(invocation).invoke().setMsgId(transport.getMsgId());
    }

    /**
     * 记录业务分发边界之外的协议失败。无法解出服务时使用监听实例维度。
     *
     * @param result 协议拒绝、解码失败或响应写入失败
     */
    public void observeTransportFailure(RpcObserver.Result result) {
        RpcObserver.publish(serverConfig.getObserver(), null, monitorInstance, RpcObserver.Kind.TRANSPORT, result, -1);
    }

    /**
     * 启动监听并返回实际端口。配置端口为 0 时由系统分配端口，节点上报使用实际绑定值。
     */
    public synchronized int bind() {
        if (listener != null) {
            return boundPort;
        }
        Integer port = serverConfig.getServer().getPort();
        if (port == null || port < 0 || port > 65535) {
            throw new RpcException("Configure a valid easy4j.rpc.server.port (0-65535)");
        }
        List<RpcProtocol> protocols = serverConfig.getServer().getProtocols().stream()
                .map(RpcProtocols::get).distinct().collect(Collectors.toList());
        if (protocols.isEmpty()) {
            throw new RpcException("Configure at least one easy4j.rpc.server.protocols entry");
        }
        if (serverConfig.getRegisterType() != RegisterType.NONE
                && (serverConfig.getServer().getHeartInfoReportFixRateMilli() == null
                    || serverConfig.getServer().getHeartInfoReportFixRateMilli() <= 0)) {
            throw new RpcException("RPC heartbeat report period must be positive");
        }
        try {
            RpcShutdown.track(this, RpcShutdown.Phase.SERVER);
            if (serverConfig.getRegisterType() != RegisterType.NONE) {
                RegistryFactory.get(serverConfig).start();
            }
            int threads = Math.max(2, Runtime.getRuntime().availableProcessors());
            executorService = Easy4jThreads.newThreadPool(threads, threads * 2, 60, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(2048),
                    Easy4jThreads.threadFactory("e4j-rpc-invoke-", new NamedThreadFactory("e4j-rpc-invoke-", true)),
                    new ThreadPoolExecutor.AbortPolicy());
            bossGroup = getEventLoop(1);
            workerGroup = getEventLoop(Math.min(threads, 8));
            // Netty bootstraps are assigned event loops once per bind.
            ServerBootstrap activeBootstrap = bootstrap.config().group() == null ? bootstrap : new ServerBootstrap();
            activeBootstrap.group(bossGroup, workerGroup)
                    .channel(getMainServerChannel())
                    .option(ChannelOption.SO_BACKLOG, serverConfig.getServer().getSoBackLog())
                    .option(ChannelOption.SO_REUSEADDR, serverConfig.getServer().isSoReuseAddr())
                    .childOption(ChannelOption.SO_KEEPALIVE, serverConfig.isSoKeepLive())
                    .childOption(ChannelOption.TCP_NODELAY, serverConfig.isTcpNodeDelay())
                    .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK, new WriteBufferWaterMark(
                            serverConfig.getWriteBufferLowWaterMark(), serverConfig.getWriteBufferHighWaterMark()))
                    .childHandler(new ChannelInitializer<Channel>() {
                        @Override
                        protected void initChannel(Channel channel) {
                            channel.pipeline().addLast(channelCountHandler, new ReadTimeoutHandler(45),
                                    new ProtocolDetector(protocols, RpcServer.this));
                        }
                    });
            /*
             * 直连演示可以只监听回环地址。先记录通道再等待绑定结果，
             * 即使绑定失败或线程中断也能在关闭时回收通道。
             */
            String address = serverConfig.getServer().getBindAddress();
            var binding = StrUtil.isBlank(address) ? activeBootstrap.bind(port) : activeBootstrap.bind(address, port);
            listener = binding.channel();
            binding.sync();
            boundPort = ((InetSocketAddress) listener.localAddress()).getPort();
            ServerPortChannelManager.initPortChannelSet(boundPort);
            startTime = System.currentTimeMillis();
            NodeHeartbeatManager.initPort(boundPort);
            heartbeat = new NodeHeartbeatManager(boundPort, startTime, serverConfig,
                    protocols.stream().map(RpcProtocol::name).map(RpcProtocols::normalize).collect(Collectors.toList()));
            heartbeat.setVersions(this::versions);
            String serverName = serverConfig.getServer().getServerName();
            if (StrUtil.isNotBlank(serverName)) {
                services.add(serverName);
            }
            if (serverConfig.getObserver() != RpcObserver.NONE) {
                /*
                 * 独立捕获本次绑定的快照提供者，关闭或重绑时后台读取不依赖可变字段。
                 */
                NodeHeartbeatManager source = heartbeat;
                Set<String> exportedServices = Set.copyOf(services);
                monitorInstance = new Host(RpcRequest.CurrentIpHolder.CURRENT_IP, boundPort).getAddress()
                        + "/" + UUID.randomUUID();
                removeMonitorInstance = serverConfig.getObserver().register(monitorInstance, () -> {
                    Map<String, NodeHeartbeatInfo> snapshots = new HashMap<>();
                    exportedServices.forEach(service -> snapshots.put(service, source.buildHeart(service)));
                    return snapshots;
                });
            }
            for (String service : services) {
                DefaultServerNode.INSTANCE.registry(heartbeat, service, serverConfig);
            }
            return boundPort;
        } catch (InterruptedException e) {
            close();
            Thread.currentThread().interrupt();
            throw new RpcException("Interrupted while binding RPC server", e);
        } catch (Exception e) {
            close();
            throw new RpcException("Cannot start RPC server on port " + port, e);
        }
    }

    /**
     * Run the listener until it is closed.
     */
    public void start() {
        Channel channel;
        synchronized (this) {
            bind();
            channel = listener;
        }
        try {
            channel.closeFuture().sync();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            close();
        }
    }

    /**
     * 关闭监听、撤销服务注册并释放线程组。
     */
    @Override
    public synchronized void close() {
        removeMonitorInstance.run();
        removeMonitorInstance = () -> {};
        monitorInstance = null;
        if (listener != null) {
            listener.close();
            listener = null;
        }
        if (heartbeat != null) {
            DefaultServerNode.INSTANCE.unRegistry(heartbeat);
            heartbeat = null;
        }
        if (boundPort != 0) {
            ServerPortChannelManager.closePort(boundPort);
            boundPort = 0;
        }
        if (bossGroup != null) {
            bossGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
            bossGroup = null;
        }
        if (workerGroup != null) {
            workerGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
            workerGroup = null;
        }
        if (executorService != null) {
            executorService.shutdownNow();
        }
        RpcShutdown.untrack(this);
    }

    /**
     * 缓存用于服务调用的方法与 Spring 管理的目标对象。
     */
    private static class ExportedMethod {
        /**
         * 导出的契约方法。
         */
        final Method method;
        /**
         * 实际执行业务方法的目标对象。
         */
        final Object target;

        /**
         * 保存一次服务方法导出的反射信息。
         */
        ExportedMethod(Method method, Object target) {
            this.method = method;
            this.target = target;
        }
    }
}
