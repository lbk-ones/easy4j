package easy4j.infra.rpc.server;

import cn.hutool.core.thread.NamedThreadFactory;
import cn.hutool.core.util.StrUtil;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.config.NettyBootStrap;
import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.domain.Transport;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.enums.RpcResponseStatus;
import easy4j.infra.rpc.exception.RpcException;
import easy4j.infra.rpc.heart.NettyHeartbeatHandler;
import easy4j.infra.rpc.heart.NodeHeartbeatManager;
import easy4j.infra.rpc.protocol.ProtocolDetector;
import easy4j.infra.rpc.protocol.RpcProtocol;
import easy4j.infra.rpc.protocol.RpcProtocols;
import easy4j.infra.rpc.registry.RegistryFactory;
import easy4j.infra.rpc.serializable.SerializableFactory;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    @Getter
    private static volatile long startTime;
    public final E4jRpcConfig serverConfig;
    public final ServerBootstrap bootstrap = new ServerBootstrap();
    public final RpcServerHandler rpcServerHandler = new RpcServerHandler(this);
    public final NettyHeartbeatHandler nettyHeartbeatHandler = new NettyHeartbeatHandler(true);
    public final ChannelCountHandler channelCountHandler = new ChannelCountHandler();

    private final Map<List<String>, ExportedMethod> exports = new ConcurrentHashMap<>();
    private final Set<String> services = new HashSet<>();
    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private ExecutorService executorService;
    private Channel listener;
    private NodeHeartbeatManager heartbeat;
    private int boundPort;

    public RpcServer(E4jRpcConfig serverConfig) {
        super(false);
        this.serverConfig = serverConfig;
    }

    /**
     * 在绑定监听端口前导出指定契约。普通 RPC 调用使用服务名、契约类名、方法名及参数类型列表定位方法。
     */
    public synchronized <T> void export(String serviceName, Class<T> api, T target) {
        if (listener != null) {
            throw new IllegalStateException("Export RPC services before binding the server");
        }
        if (StrUtil.isBlank(serviceName) || serviceName.contains("/") || !api.isInstance(target)) {
            throw new IllegalArgumentException("RPC export requires a service name and an instance of " + api.getName());
        }
        services.add(serviceName);
        exportMethods(serviceName, api, target);
    }

    private void exportMethods(String serviceName, Class<?> api, Object target) {
        for (Method method : api.getMethods()) {
            if (method.getDeclaringClass() == Object.class || Modifier.isStatic(method.getModifiers())
                    || method.isBridge() || method.isSynthetic()) {
                continue;
            }
            String[] types = Arrays.stream(method.getParameterTypes()).map(Class::getName).toArray(String[]::new);
            List<String> key = methodKey(serviceName, api.getName(), method.getName(), types);
            ExportedMethod previous = exports.putIfAbsent(key, new ExportedMethod(method, target));
            if (previous != null && previous.target != target) {
                throw new RpcException("Duplicate RPC export: " + key);
            }
        }
        for (Class<?> parent : api.getInterfaces()) {
            exportMethods(serviceName, parent, target);
        }
    }

    private static List<String> methodKey(String service, String api, String method, String[] types) {
        String[] key = new String[3 + types.length];
        key[0] = service;
        key[1] = api;
        key[2] = method;
        System.arraycopy(types, 0, key, 3, types.length);
        return Arrays.asList(key);
    }

    public RpcResponse invokeHttp(RpcRequest request, Transport transport) {
        if (request.mayBeHandler()) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.UNSUPPORTED_OPERATION);
        }
        return invokeExported(request, transport, true);
    }

    public RpcResponse invokeEasy4j(RpcRequest request, Transport transport) {
        if (request.mayBeHandler()) {
            return new RpcServerWrapper(new ServerMethodInvoke(request, transport))
                    .invoke().setMsgId(transport.getMsgId());
        }
        return invokeExported(request, transport, SerializableFactory.get(serverConfig)
                instanceof easy4j.infra.rpc.serializable.JacksonSerializable);
    }

    private RpcResponse invokeExported(RpcRequest request, Transport transport, boolean json) {
        String service = StrUtil.blankToDefault(request.getServiceName(), serverConfig.getServer().getServerName());
        String[] parameterTypes = request.getParameterTypes();
        ExportedMethod exported = parameterTypes == null ? null
                : exports.get(methodKey(service, request.getInterfaceIdentify(), request.getMethodName(), parameterTypes));
        if (exported == null) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.RESOURCE_NOT_FOUND);
        }
        ServerMethodInvoke invocation = new ServerMethodInvoke(request, transport, exported.method, exported.target, json);
        return new RpcServerWrapper(invocation).invoke().setMsgId(transport.getMsgId());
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
            if (serverConfig.getRegisterType() != RegisterType.NONE) {
                RegistryFactory.get(serverConfig).start();
            }
            int threads = Math.max(2, Runtime.getRuntime().availableProcessors());
            executorService = new ThreadPoolExecutor(threads, threads * 2, 60, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(2048), new NamedThreadFactory("e4j-rpc-invoke-", true));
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
            // Store the channel before waiting so close() can clean up a failed/interrupted bind.
            var binding = activeBootstrap.bind(port);
            listener = binding.channel();
            binding.sync();
            boundPort = ((InetSocketAddress) listener.localAddress()).getPort();
            ServerPortChannelManager.initPortChannelSet(boundPort);
            startTime = System.currentTimeMillis();
            NodeHeartbeatManager.initPort(boundPort);
            heartbeat = new NodeHeartbeatManager(boundPort, startTime, serverConfig,
                    protocols.stream().map(RpcProtocol::name).map(RpcProtocols::normalize).collect(Collectors.toList()));
            String serverName = serverConfig.getServer().getServerName();
            if (StrUtil.isNotBlank(serverName)) {
                services.add(serverName);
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

    /** Run the listener until it is closed. */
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

    @Override
    public synchronized void close() {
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
    }

    private static class ExportedMethod {
        final Method method;
        final Object target;

        ExportedMethod(Method method, Object target) {
            this.method = method;
            this.target = target;
        }
    }
}
