package easy4j.infra.rpc.client;

import cn.hutool.core.util.StrUtil;
import easy4j.infra.rpc.config.CommonConstant;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.config.NettyBootStrap;
import easy4j.infra.rpc.domain.FilterAttributes;
import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.domain.Transport;
import easy4j.infra.rpc.enums.FrameType;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.enums.RetryType;
import easy4j.infra.rpc.enums.RpcResponseStatus;
import easy4j.infra.rpc.exception.RpcException;
import easy4j.infra.rpc.exception.RpcTimeoutException;
import easy4j.infra.rpc.heart.NettyHeartbeatHandler;
import easy4j.infra.rpc.protocol.Easy4jProtocol;
import easy4j.infra.rpc.protocol.RpcProtocol;
import easy4j.infra.rpc.protocol.RpcProtocols;
import easy4j.infra.rpc.registry.jdbc.ServiceManagement;
import easy4j.infra.rpc.exception.RpcNotSentException;
import easy4j.infra.rpc.exception.RpcOutcomeUnknownException;
import easy4j.infra.rpc.serializable.JacksonSerializable;
import easy4j.infra.rpc.serializable.SerializableFactory;
import easy4j.infra.rpc.server.DefaultServerNode;
import easy4j.infra.rpc.server.Node;
import easy4j.infra.rpc.utils.ChannelUtils;
import easy4j.infra.rpc.utils.Host;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.AttributeKey;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * RPC 客户端，负责直连、服务发现、协议选择和传输重试。
 * 直连 URL 的协议优先于客户端默认协议。通过注册中心调用时，按默认协议筛选健康节点，再应用负载均衡。
 */
@Slf4j
public class RpcClient extends NettyBootStrap implements AutoCloseable {
    static final AttributeKey<Host> REMOTE = AttributeKey.valueOf("easy4j.rpc.remote");
    @Getter
    private final E4jRpcConfig rpcConfig;
    @Getter
    private final EventLoopGroup workerGroup;
    private final Bootstrap bootstrap;
    private final Map<Host, Channel> channels = new ConcurrentHashMap<>();
    private final Map<Host, ChannelFuture> connecting = new HashMap<>();
    @Getter
    private volatile boolean closed;

    public RpcClient(E4jRpcConfig rpcConfig) {
        super(true);
        this.rpcConfig = rpcConfig;
        RpcProtocols.get(rpcConfig.getClient().getProtocol());
        int connectTimeout = Math.toIntExact(rpcConfig.getClient().getConnectTimeOutMillis());
        if (connectTimeout <= 0) {
            throw new IllegalArgumentException("RPC connect timeout must be positive");
        }
        WriteBufferWaterMark watermark = new WriteBufferWaterMark(
                rpcConfig.getWriteBufferLowWaterMark(), rpcConfig.getWriteBufferHighWaterMark());
        workerGroup = getEventLoop(1);
        RpcClientHandler handler = new RpcClientHandler(this);
        NettyHeartbeatHandler heartbeat = new NettyHeartbeatHandler(false);
        bootstrap = new Bootstrap().group(workerGroup).channel(getMainClientChannel())
                .option(ChannelOption.SO_KEEPALIVE, rpcConfig.isSoKeepLive())
                .option(ChannelOption.TCP_NODELAY, rpcConfig.isTcpNodeDelay())
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectTimeout)
                .option(ChannelOption.SO_SNDBUF, rpcConfig.getSoSndBuf())
                .option(ChannelOption.SO_RCVBUF, rpcConfig.getSoRcvBuf())
                .option(ChannelOption.WRITE_BUFFER_WATER_MARK, watermark)
                .handler(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel channel) {
                        channel.pipeline().addLast(new IdleStateHandler(45, 10, 0, TimeUnit.SECONDS));
                        Easy4jProtocol.configureCodec(channel.pipeline());
                        channel.pipeline().addLast(heartbeat, handler, new RpcReconnectHandler(RpcClient.this));
                    }
                });
    }

    public static Map<Host, Channel> getCacheChannel() {
        return RpcClientFactory.getClient().channels;
    }

    public Channel getChannel(Host host) {
        return host == null ? null : createChannel(host, true);
    }

    /**
     * 缓存活动的 Easy4j 通道，并让对同一地址的并发建连共享一个 Future。
     */
    synchronized ChannelFuture connect(Host host) {
        if (closed) {
            throw new RpcException("RPC client is closed");
        }
        Channel existing = channels.get(host);
        if (existing != null && existing.isActive()) {
            return existing.newSucceededFuture();
        }
        ChannelFuture pending = connecting.get(host);
        if (pending != null) {
            return pending;
        }
        ChannelFuture future = bootstrap.clone().attr(REMOTE, host)
                .connect(InetSocketAddress.createUnresolved(host.getIp(), host.getPort()));
        connecting.put(host, future);
        future.addListener((ChannelFutureListener) connection -> {
            synchronized (RpcClient.this) {
                if (connecting.remove(host, future) && !closed && connection.isSuccess() && connection.channel().isActive()) {
                    channels.put(host, connection.channel());
                } else {
                    stopChannel(connection.channel());
                }
            }
        });
        return future;
    }

    public Channel createChannel(Host host, boolean sync) {
        ChannelFuture future = connect(host);
        if (!sync) {
            return null;
        }
        try {
            future.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RpcException("Interrupted while connecting to " + host, e);
        }
        if (!future.isSuccess()) {
            throw new RpcException("Cannot connect to " + host, future.cause()).setWillRetry(true);
        }
        return future.channel();
    }

    boolean removeChannel(Host host, Channel channel) {
        return channels.remove(host, channel);
    }

    public synchronized void closeChannel(Host host) {
        Channel channel = channels.remove(host);
        if (channel != null) {
            stopChannel(channel);
        }
        ChannelFuture pending = connecting.remove(host);
        if (pending != null) {
            stopChannel(pending.channel());
        }
    }

    private void stopChannel(Channel channel) {
        channel.attr(ChannelUtils.IS_RECONNECT).set(false);
        channel.close();
    }

    public synchronized void closeAllChannels() {
        channels.values().forEach(this::stopChannel);
        channels.clear();
        connecting.values().forEach(future -> stopChannel(future.channel()));
        connecting.clear();
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        closeAllChannels();
        workerGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
    }

    public RpcResponse sendRequestSync(RpcRequest request) {
        return sendRequestSync(request, null, null);
    }

    public RpcResponse sendRequestSync(RpcRequest request, Host host) throws RpcException {
        return sendRequestSync(request, host, null);
    }

    RpcResponse sendRequestSync(RpcRequest request, Host host, FilterAttributes attributes) {
        String serviceName = request.getServiceName();
        if (host == null) {
            if (StrUtil.isBlank(serviceName)) {
                return RpcResponse.error(RpcResponse.ERROR_MSG_ID, RpcResponseStatus.SERVICE_NAME_NOT_BE_NULL);
            }
            if (rpcConfig.getRegisterType() == RegisterType.NONE) {
                return RpcResponse.error(RpcResponse.ERROR_MSG_ID, RpcResponseStatus.REGISTRY_IS_NONE);
            }
            String protocol = rpcConfig.getClient().getProtocol();
            Node node = DefaultServerNode.INSTANCE.selectNodeByServerName(serviceName, rpcConfig.getLbType(), rpcConfig, protocol);
            if (node == null) {
                throw new RpcException("No available " + protocol + " provider for " + serviceName).setWillRetry(true);
            }
            host = node.getHost();
        }
        return invoke(request, host, attributes);
    }

    /**
     * 阻塞重试仅用于明确未发送的请求，所有尝试共享同一等待预算。
     */
    private RpcResponse invoke(RpcRequest request, Host host, FilterAttributes attributes) {
        RpcProtocol protocol = protocol(host);
        ServiceManagement policy = ServiceManagement.getServiceManagement(request.getServiceName(), host, rpcConfig);
        long timeout = timeout(policy, attributes);
        int maxRetries = policy.get(ServiceManagement::getInvokeRetryMaxCount, rpcConfig,
                config -> attributes != null && attributes.getInvokeRetryMaxCount() != null
                        ? attributes.getInvokeRetryMaxCount() : config.getInvokeRetryMaxCount());
        RetryType retryType = policy.get(ServiceManagement::getRetryType, rpcConfig, E4jRpcConfig::getRetryType);
        InvocationDeadline deadline = new InvocationDeadline(timeout, host);
        for (int attempt = 0; ; attempt++) {
            try {
                return protocol.invoke(this, request, host, deadline.remainingMillis()).setCost(deadline.elapsedMillis());
            } catch (RpcNotSentException e) {
                if (retryType != RetryType.BLOCK || attempt >= maxRetries) {
                    throw e;
                }
            }
        }
    }

    private long timeout(ServiceManagement policy, FilterAttributes attributes) {
        long timeout = policy.get(ServiceManagement::getInvokeTimeOutMillis, rpcConfig,
                config -> attributes != null && attributes.getTimeOut() > 0
                        ? attributes.getTimeOut() : config.getClient().getInvokeTimeOutMillis());
        if (timeout <= 0) {
            throw new RpcException("RPC invoke timeout must be positive");
        }
        return timeout;
    }

    private RpcProtocol protocol(Host host) {
        return RpcProtocols.get(host.getProtocol() == null ? rpcConfig.getClient().getProtocol() : host.getProtocol());
    }

    /**
     * 为一次发送创建独立请求 ID，等待对应响应。成功、失败、超时或中断时都移除等待记录。
     */
    public RpcResponse invokeEasy4j(RpcRequest request, Host host, long timeoutMillis) {
        InvocationDeadline deadline = new InvocationDeadline(timeoutMillis, host);
        ChannelFuture connection = connect(host);
        try {
            if (!connection.await(deadline.remainingMillis())) {
                throw new RpcTimeoutException(host.getAddress(), timeoutMillis);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RpcException("Interrupted while connecting to " + host, e);
        }
        if (!connection.isSuccess()) {
            throw new RpcNotSentException("Cannot connect to " + host, connection.cause());
        }
        Channel channel = connection.channel();
        var serializer = SerializableFactory.get(rpcConfig);
        Transport transport = Transport.of(FrameType.REQUEST, serializer.serializable(request));
        long msgId = transport.getMsgId();
        ResFuture future = new ResFuture(msgId, deadline.remainingMillis());
        try {
            channel.writeAndFlush(transport).addListener(write -> {
                if (!write.isSuccess()) {
                    future.setCause(write.cause());
                    future.setSendOk(false);
                    future.putResponse(null);
                }
            });
            RpcResponse response = future.waitResponse();
            if (!future.isSendOk()) {
                throw new RpcOutcomeUnknownException("Easy4j RPC write failed for " + host, future.getCause()).setMsgId(msgId);
            }
            if (response == null) {
                throw new RpcTimeoutException(host.getAddress(), timeoutMillis).setMsgId(msgId);
            }
            return response.setJsonResult(serializer instanceof JacksonSerializable);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RpcOutcomeUnknownException("Interrupted while calling " + host, e).setMsgId(msgId);
        } finally {
            future.remove();
        }
    }

    public ChannelFuture sendEasy4jAsync(RpcRequest request, Host host) {
        return sendEasy4jAsync(request, host, rpcConfig.getClient().getInvokeTimeOutMillis());
    }

    public ChannelFuture sendEasy4jAsync(RpcRequest request, Host host, long timeoutMillis) {
        InvocationDeadline deadline = new InvocationDeadline(timeoutMillis, host);
        Transport transport = Transport.of(FrameType.REQUEST, SerializableFactory.get(rpcConfig).serializable(request));
        ChannelFuture connection = connect(host);
        var sent = connection.channel().newPromise();
        var timer = workerGroup.next().schedule(() -> sent.tryFailure(new RpcTimeoutException(host.getAddress(), timeoutMillis)),
                deadline.remainingMillis(), TimeUnit.MILLISECONDS);
        sent.addListener(done -> timer.cancel(false));
        connection.addListener((ChannelFutureListener) future -> {
            if (sent.isDone() || deadline.isExpired()) {
                sent.tryFailure(new RpcTimeoutException(host.getAddress(), timeoutMillis));
                return;
            }
            if (!future.isSuccess()) {
                sent.tryFailure(new RpcNotSentException("Cannot connect to " + host, future.cause()));
            } else {
                future.channel().writeAndFlush(transport).addListener(write -> {
                    if (write.isSuccess()) {
                        sent.trySuccess();
                    } else {
                        sent.tryFailure(new RpcOutcomeUnknownException("Easy4j RPC write failed for " + host, write.cause()));
                    }
                });
            }
        });
        return sent;
    }

    public ChannelFuture sendRequestASync(RpcRequest request, Host host) {
        return sendRequestASync(request, host, null);
    }

    private ChannelFuture sendRequestASync(RpcRequest request, Host host, FilterAttributes attributes) {
        ServiceManagement policy = ServiceManagement.getServiceManagement(request.getServiceName(), host, rpcConfig);
        RpcProtocol protocol = protocol(host);
        long timeout = timeout(policy, attributes);
        return protocol.sendAsync(this, request, host, timeout);
    }

    public boolean sendRequestBroadCast(RpcRequest request) {
        return sendRequestBroadCast(request, null);
    }

    boolean sendRequestBroadCast(RpcRequest request, FilterAttributes attributes) {
        boolean broadcast = request.matchAttachment(CommonConstant.IS_BROAD_CAST, "true");
        if (!broadcast || rpcConfig.getRegisterType() == RegisterType.NONE) {
            return false;
        }
        boolean async = request.matchAttachment(CommonConstant.IS_BROAD_CAST_ASYNC, "true");
        String protocol = RpcProtocols.normalize(rpcConfig.getClient().getProtocol());
        for (Node node : DefaultServerNode.INSTANCE.availableNodes(request.getServiceName(), rpcConfig, protocol)) {
            Host host = node.getHost();
            try {
                if (async) {
                    sendRequestASync(request, host, attributes).addListener(future -> {
                        if (!future.isSuccess()) {
                            log.warn("RPC broadcast to {} failed", host, future.cause());
                        }
                    });
                } else {
                    invoke(request, host, attributes);
                }
            } catch (RuntimeException e) {
                log.warn("RPC broadcast to {} failed", host, e);
            }
        }
        return true;
    }
}
