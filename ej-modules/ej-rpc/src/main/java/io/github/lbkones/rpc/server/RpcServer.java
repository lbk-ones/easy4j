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

import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.config.NettyBootStrap;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.heart.NettyHeartbeatHandler;
import io.github.lbkones.rpc.heart.NodeHeartbeatInfo;
import io.github.lbkones.rpc.heart.NodeHeartbeatManager;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.monitor.RpcObserver;
import io.github.lbkones.rpc.protocol.ProtocolDetector;
import io.github.lbkones.rpc.protocol.RpcProtocol;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.rpc.server.handlers.ChannelCountHandler;
import io.github.lbkones.rpc.server.handlers.RpcServerHandler;
import io.github.lbkones.rpc.server.serverhandlers.EchoServerHandler;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.rpc.utils.RpcShutdown;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.handler.timeout.ReadTimeoutHandler;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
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
 * 用 bind 启动监听并取得实际端口，用 start 启动后阻塞等待监听结束。
 * 普通监听对外发布主服务状态，模块专用直连监听只使用自己的线程组和导出目录。
 * 关闭时停止上报、注销节点并释放连接和线程资源。
 */
@Getter
@Slf4j
public class RpcServer extends NettyBootStrap implements AutoCloseable {
    /**
     * 在解码前失败的传输事件没有可用的耗时样本。
     */
    private static final int NO_DURATION_SAMPLE = -1;

    /**
     * 定位导出方法时，服务名、版本、接口和方法名排在参数类型之前。
     */
    private static final int METHOD_KEY_PREFIX_SIZE = 4;
    /**
     * 找到第二个服务即可判定无法唯一推断服务名。
     */
    private static final int AMBIGUOUS_SERVICE_COUNT = 2;
    /**
     * 业务线程数至少保证两个并发执行槽位。
     */
    private static final int MIN_INVOKE_THREADS = 2;
    /**
     * 业务线程池上限相对核心线程数的倍数。
     */
    private static final int MAX_INVOKE_THREAD_FACTOR = 2;
    /**
     * 业务线程池中空闲非核心线程的存活秒数。
     */
    private static final int INVOKE_KEEP_ALIVE_SECONDS = 60;
    /**
     * 任务等待队列的有界容量。
     */
    private static final int INVOKE_QUEUE_CAPACITY = 2_048;
    /**
     * 监听连接的事件循环线程数。
     */
    private static final int ACCEPT_THREADS = 1;
    /**
     * 网络读写使用的最大事件循环线程数。
     */
    private static final int MAX_IO_THREADS = 8;
    /**
     * 端口为零时由操作系统分配，关闭后恢复未绑定状态。
     */
    private static final int UNBOUND_PORT = 0;
    /**
     * 统一的 RPC 业务线程名前缀。
     */
    private static final String INVOKE_THREAD_PREFIX = "e4j-rpc-invoke-";

    /**
     * 兼容历史接口使用的服务启动时间。
     */
    @Getter
    private static volatile long startTime;

    /**
     * 专用直连端点不能覆盖宿主的静态端口、启动时间或复用其自定义命令入口。
     */
    @Getter(AccessLevel.NONE)
    private final boolean isolated;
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
     * 创建常规服务端并保存配置，绑定后继续向历史接口发布全局端口和启动时间。
     *
     * @param serverConfig 服务端运行配置，调用方在绑定前完成设置
     */
    public RpcServer(E4jRpcConfig serverConfig) {
        this(serverConfig, false);
    }

    /**
     * 创建独立的模块直连端点。适用于另行管理发现和心跳的内部通信，
     * 只接收本实例导出的契约和内置探活，不接管宿主的注册、监控实例或 SPI 命令。
     *
     * @param serverConfig 该端点独占的配置，绑定时注册类型必须为 NONE
     * @return 尚未绑定的监听实例，由调用方负责导出、绑定和关闭
     */
    public static RpcServer isolated(E4jRpcConfig serverConfig) {
        return new RpcServer(serverConfig, true);
    }

    /**
     * 固定当前实例的监听方式。重复绑定不会改变它与宿主应用的隔离关系。
     *
     * @param serverConfig 当前实例的服务配置
     * @param isolated 是否使用专用直连模式
     */
    private RpcServer(E4jRpcConfig serverConfig, boolean isolated) {
        super(false);
        this.serverConfig = serverConfig;
        this.isolated = isolated;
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
        if (StrUtil.isBlank(serviceName) || serviceName.contains(SP.SLASH) || !api.isInstance(target)) {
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
        String[] key = new String[METHOD_KEY_PREFIX_SIZE + types.length];
        int index = 0;
        key[index++] = service;
        key[index++] = version;
        key[index++] = api;
        key[index] = method;
        System.arraycopy(types, 0, key, METHOD_KEY_PREFIX_SIZE, types.length);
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
     * 按实际解码方式分发二进制请求，保留 JSON 泛型转换。专用端点不处理宿主 SPI 命令。
     *
     * @param request 已解码的二进制请求
     * @param transport 本次请求的报文及响应标识
     * @param json 是否按导出方法签名转换 JSON 泛型参数
     * @return 导出契约的调用结果、探活结果或拒绝状态
     */
    public RpcResponse invokeEasy4j(RpcRequest request, Transport transport, boolean json) {
        if (request.matchHandler(RpcCallMetadata.ECHO)) {
            return invokeEcho(request, transport);
        }
        if (request.mayBeHandler()) {
            if (isolated) {
                return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.UNSUPPORTED_OPERATION);
            }
            return new RpcServerWrapper(new ServerMethodInvoke(request, transport))
                    .invoke().setMsgId(transport.getMsgId());
        }
        return invokeExported(request, transport, json, RpcObserver.Kind.SERVER);
    }

    /**
     * 通过同一导出目录及服务端过滤链执行本地调用，专用端点与网络调用沿用一致的命令限制。
     *
     * @param request 本地请求，无需网络编解码
     * @return 导出方法或探活响应，专用端点拒绝其他命令
     */
    public RpcResponse invokeLocal(RpcRequest request) {
        Transport transport = Transport.of(FrameType.CALL_REQUEST);
        if (isolated && request.mayBeHandler() && !request.matchHandler(RpcCallMetadata.ECHO)) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.UNSUPPORTED_OPERATION);
        }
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
        List<String> services = contracts.keySet().stream().filter(service -> exports(service, version, api)).limit(AMBIGUOUS_SERVICE_COUNT).toList();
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
        RpcObserver.publish(serverConfig.getObserver(), null, monitorInstance, RpcObserver.Kind.TRANSPORT,
                result, NO_DURATION_SAMPLE);
    }

    /**
     * 启动监听。配置端口为 0 时由系统分配端口，普通服务使用实际端口发布心跳。
     * 专用直连端点保留独立的网络线程和停机登记，跳过全局状态发布。
     *
     * @return 实际端口，已绑定时返回上次绑定的端口
     * @throws RpcException 端口、注册类型或协议配置不合法，或者绑定失败
     */
    public synchronized int bind() {
        if (listener != null) {
            return boundPort;
        }
        if (isolated && serverConfig.getRegisterType() != RegisterType.NONE) {
            throw new RpcException("独立直连端点的注册类型必须为 NONE");
        }
        Integer port = serverConfig.getServer().getPort();
        if (port == null || !NetUtil.isValidPort(port)) {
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
                IntegratedFactory.getRegistry(serverConfig).start();
            }
            int threads = Math.max(MIN_INVOKE_THREADS, Runtime.getRuntime().availableProcessors());
            executorService = Easy4jThreads.newThreadPool(
                    threads, threads * MAX_INVOKE_THREAD_FACTOR, INVOKE_KEEP_ALIVE_SECONDS, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(INVOKE_QUEUE_CAPACITY),
                    Easy4jThreads.threadFactory(INVOKE_THREAD_PREFIX, new NamedThreadFactory(INVOKE_THREAD_PREFIX, true)),
                    new ThreadPoolExecutor.AbortPolicy());
            bossGroup = getEventLoop(ACCEPT_THREADS);
            workerGroup = getEventLoop(Math.min(threads, MAX_IO_THREADS));
            /*
             * Netty 的引导对象只能绑定一次线程组，重新监听时需要重新创建。
             */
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
                        /**
                         * 专用端点只由本实例的网络线程组管理连接，不加入全局端口表。
                         *
                         * @param channel 新接入的客户端连接
                         */
                        @Override
                        protected void initChannel(Channel channel) {
                            if (!isolated) {
                                channel.pipeline().addLast(channelCountHandler);
                            }
                            channel.pipeline().addLast(new ReadTimeoutHandler(READ_IDLE_SECONDS),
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
            InetSocketAddress localAddress = (InetSocketAddress) listener.localAddress();
            boundPort = localAddress.getPort();
            /*
             * 内部通信已有独立的节点发现机制。即使宿主使用 NONE，也要保留它通过
             * 旧版接口公布的端口和启动时间，避免两个监听相互覆盖。
             */
            if (isolated) {
                return boundPort;
            }
            ServerPortChannelManager.initPortChannelSet(boundPort);
            startTime = SystemClock.now();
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
                        + SP.SLASH + UUID.randomUUID();
                removeMonitorInstance = serverConfig.getObserver().register(monitorInstance, () -> {
                    Map<String, NodeHeartbeatInfo> snapshots = new HashMap<>();
                    exportedServices.forEach(service -> snapshots.put(service, source.buildHeart(service)));
                    return snapshots;
                });
            }
            for (String service : services) {
                DefaultServerNode.INSTANCE.registry(heartbeat, service, serverConfig);
            }
            logClientSettings(localAddress, protocols.get(0).name());
            return boundPort;
        } catch (InterruptedException e) {
            close();
            Thread.currentThread().interrupt();
            throw new RpcException("Interrupted while binding RPC server", e);
        } catch (Exception e) {
            close();
            if (!isolated && e instanceof BindException) {
                throw new RpcException("RPC 监听失败，请检查绑定地址及端口 " + port
                        + " 是否被占用。同机多实例可修改 easy4j.rpc.server.port，"
                        + "直连客户端同步修改 easy4j.rpc.client.port", e);
            }
            throw new RpcException("Cannot start RPC server on port " + port, e);
        }
    }

    /**
     * 在普通监听器注册成功后给出客户端接入方式。通配监听使用心跳公布的主机，
     * 限定监听使用实际绑定的地址，系统分配的端口也以绑定结果为准。日志不包含注册中心连接凭据。
     *
     * @param localAddress 已经绑定的监听地址及实际端口
     * @param protocol 首个启用的协议，供直连示例使用
     */
    private void logClientSettings(InetSocketAddress localAddress, String protocol) {
        String host = localAddress.getAddress().isAnyLocalAddress()
                ? RpcRequest.CurrentIpHolder.CURRENT_IP : localAddress.getAddress().getHostAddress();
        String endpoint = new Host(host, localAddress.getPort()).getAddress();
        /*
         * 心跳集合还可能包括没有导出契约的应用名，直连示例只使用实际导出的服务。
         */
        String service = contracts.keySet().stream().sorted().findFirst().orElse("<服务名>");
        log.info("Easy4j RPC 已启动，监听 {}，注册类型 {}，服务 {}。单服务直连可配置 "
                        + "easy4j.rpc.reference.{}.url={}://{}",
                endpoint, serverConfig.getRegisterType(), services, service, protocol, endpoint);
        if (serverConfig.getRegisterType() != RegisterType.NONE) {
            log.info("RPC 客户端共享同一注册中心，设置 easy4j.rpc.register-type={} 后按服务名发现，无需配置端口",
                    serverConfig.getRegisterType());
        } else {
            String port = boundPort == RpcProperties.DEFAULT_PORT ? SP.EMPTY : " easy4j.rpc.client.port=" + boundPort;
            log.info("RPC 统一直连客户端配置 easy4j.rpc.client.host={}{} easy4j.rpc.client.protocol={}",
                    host, port, protocol);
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
     * 关闭监听、撤销服务注册并释放线程组。专用监听的连接随独占的工作线程组关闭，
     * 不触碰宿主按端口维护的连接集合。允许重复关闭。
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
        if (boundPort != UNBOUND_PORT) {
            if (!isolated) {
                ServerPortChannelManager.closePort(boundPort);
            }
            boundPort = UNBOUND_PORT;
        }
        if (bossGroup != null) {
            bossGroup.shutdownGracefully(SHUTDOWN_QUIET_SECONDS, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            bossGroup = null;
        }
        if (workerGroup != null) {
            workerGroup.shutdownGracefully(SHUTDOWN_QUIET_SECONDS, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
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
