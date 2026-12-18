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
package io.github.lbkones.rpc.client;

import io.github.lbkones.rpc.codec.Codec;
import io.github.lbkones.rpc.utils.RpcShutdown;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Cache;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.codec.CallFrame;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.server.serverhandlers.EchoServerHandler;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import io.github.lbkones.rpc.config.CommonConstant;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.config.NettyBootStrap;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RetryType;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.exception.RpcTimeoutException;
import io.github.lbkones.rpc.heart.NettyHeartbeatHandler;
import io.github.lbkones.rpc.protocol.Easy4jProtocol;
import io.github.lbkones.rpc.protocol.RpcProtocol;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.registry.ServiceManagement;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.exception.RpcNotSentException;
import io.github.lbkones.rpc.exception.RpcNoProviderException;
import io.github.lbkones.rpc.monitor.RpcObserver;
import io.github.lbkones.rpc.exception.RpcOutcomeUnknownException;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import io.github.lbkones.rpc.server.DefaultServerNode;
import io.github.lbkones.rpc.server.Node;
import io.github.lbkones.rpc.utils.ChannelUtils;
import io.github.lbkones.rpc.utils.Host;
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
    /**
     * 客户端共用一个事件循环管理所有连接。
     */
    private static final int CLIENT_IO_THREADS = 1;
    /**
     * 连接处于写空闲状态达到此秒数后发送心跳。
     */
    private static final int HEARTBEAT_IDLE_SECONDS = 10;
    /**
     * 冷却和响应超时计数分别允许保留的最大实例数。
     */
    private static final int INSTANCE_CACHE_LIMIT = 10_000;
    /**
     * 已过期的冷却记录最迟在写入多少分钟后淘汰。
     */
    private static final int SUSPENSION_RETENTION_MINUTES = 1;
    /**
     * 超过此秒数未再次超时，重置实例连续超时次数。
     */
    private static final int RESPONSE_TIMEOUT_WINDOW_SECONDS = 30;
    /**
     * 连续超时达到该次数才会暂停选择此实例。
     */
    private static final int RESPONSE_TIMEOUT_THRESHOLD = 2;
    /**
     * 服务发现路径中单次调用允许的最大额外重试次数。
     */
    private static final int DISCOVERY_RETRY_LIMIT = 1;
    /**
     * 探测调用最多占用的毫秒数，同时受调用剩余期限约束。
     */
    private static final int ECHO_TIMEOUT_MILLIS = 500;

    /**
     * 记录 Easy4j 通道对应的远端地址，供断线处理使用。
     */
    static final AttributeKey<Host> REMOTE = AttributeKey.valueOf("easy4j.rpc.remote");
    /**
     * 客户端协议、治理和传输配置。
     */
    @Getter
    private final E4jRpcConfig rpcConfig;
    /**
     * 负责客户端连接、写入与响应处理的事件循环。
     */
    @Getter
    private final EventLoopGroup workerGroup;
    /**
     * 创建 Easy4j 网络通道的引导配置。
     */
    private final Bootstrap bootstrap;
    /**
     * 按地址复用已建立的通道。
     */
    private final Map<Host, Channel> channels = new ConcurrentHashMap<>();
    /**
     * 按地址合并进行中的建连操作。
     */
    private final Map<Host, ChannelFuture> connecting = new HashMap<>();
    /**
     * 关闭后拒绝新的连接请求。
     */
    @Getter
    private volatile boolean closed;

    /**
     * 消费者本地冷却状态，按服务、协议、地址和进程启动时间隔离。
     */
    private final Cache<InstanceKey, Long> suspended =
            Caffeine.newBuilder().maximumSize(INSTANCE_CACHE_LIMIT)
                    .expireAfterWrite(SUSPENSION_RETENTION_MINUTES, TimeUnit.MINUTES).build();

    /**
     * 短期记录连续响应超时，避免一次慢调用直接导致实例摘除。
     */
    private final Cache<InstanceKey, Integer> responseTimeouts =
            Caffeine.newBuilder().maximumSize(INSTANCE_CACHE_LIMIT)
                    .expireAfterWrite(RESPONSE_TIMEOUT_WINDOW_SECONDS, TimeUnit.SECONDS).build();

    /**
     * 单个实例暂时从候选列表摘除的时间。
     */
    private static final long SUSPEND_NANOS = TimeUnit.SECONDS.toNanos(2);

    /**
     * 创建并验证客户端配置，准备网络通道。
     */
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
        workerGroup = getEventLoop(CLIENT_IO_THREADS);
        RpcClientHandler handler = new RpcClientHandler();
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
                        channel.pipeline().addLast(new IdleStateHandler(
                                READ_IDLE_SECONDS, HEARTBEAT_IDLE_SECONDS, 0, TimeUnit.SECONDS));
                        Easy4jProtocol.configureCodec(channel.pipeline());
                        channel.pipeline().addLast(heartbeat, handler, new RpcReconnectHandler(RpcClient.this));
                    }
                });
        try {
            RpcShutdown.track(this, RpcShutdown.Phase.CLIENT);
        } catch (RuntimeException e) {
            close();
            throw e;
        }
    }

    /**
     * 取得当前工厂客户端的通道缓存。
     */
    public static Map<Host, Channel> getCacheChannel() {
        return RpcClientFactory.getClient().channels;
    }

    /**
     * 同步取得指定地址的活动通道。
     */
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

    /**
     * 发起连接，可选择同步等待完成。
     */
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

    /**
     * 仅在缓存仍持有指定通道时移除，避免关闭新连接。
     */
    boolean removeChannel(Host host, Channel channel) {
        return channels.remove(host, channel);
    }

    /**
     * 关闭指定地址的活动通道和待完成的连接。
     */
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

    /**
     * 禁止断线重连并关闭底层通道。
     */
    private void stopChannel(Channel channel) {
        channel.attr(ChannelUtils.IS_RECONNECT).set(false);
        channel.close();
    }

    /**
     * 关闭当前客户端持有的全部通道。
     */
    public synchronized void closeAllChannels() {
        channels.values().forEach(this::stopChannel);
        channels.clear();
        connecting.values().forEach(future -> stopChannel(future.channel()));
        connecting.clear();
    }

    /**
     * 停止客户端和事件循环并释放通道。
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        closeAllChannels();
        workerGroup.shutdownGracefully(SHUTDOWN_QUIET_SECONDS, SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        RpcShutdown.untrack(this);
    }

    /**
     * 按请求服务名发现并同步调用节点。
     */
    public RpcResponse sendRequestSync(RpcRequest request) {
        return sendRequestSync(request, null, null);
    }

    /**
     * 向指定地址发起同步调用。
     */
    public RpcResponse sendRequestSync(RpcRequest request, Host host) throws RpcException {
        return sendRequestSync(request, host, null);
    }

    /**
     * 保持既有调用入口和直连语义。
     */
    RpcResponse sendRequestSync(RpcRequest request, Host host, FilterAttributes attributes) {
        return sendRequestSync(request, host, attributes, null);
    }

    /**
     * 按已解析的引用选择直连或发现路径。
     *
     * @param request 本次调用请求
     * @param host 显式地址，为空时通过服务发现路由
     * @param attributes 旧版代理配置，可为空
     * @param url 已解析的引用配置，可为空
     * @return 同步 RPC 响应
     */
    RpcResponse sendRequestSync(RpcRequest request, Host host, FilterAttributes attributes, RpcUrl url) {
        return RpcObserver.measure(rpcConfig.getObserver(), request, request == null ? null : request.getServiceName(),
                null, RpcObserver.Kind.CLIENT, () -> routeSync(request, host, attributes, url));
    }

    /**
     * 校验调用元数据并按传输路由执行，交由外层记录一次逻辑调用结果。
     *
     * @param request 本次调用请求
     * @param host 显式地址，为空时使用注册发现
     * @param attributes 旧版代理配置，可为空
     * @param url 已解析的引用配置，可为空
     * @return 同步 RPC 响应
     */
    private RpcResponse routeSync(RpcRequest request, Host host, FilterAttributes attributes, RpcUrl url) {
        RpcCallMetadata.ensure(request);
        String service = request.getServiceName();
        if (host != null) {
            return invoke(request, host, attributes, url);
        }
        if (StrUtil.isBlank(service)) {
            return RpcResponse.error(RpcResponse.ERROR_MSG_ID, RpcResponseStatus.SERVICE_NAME_NOT_BE_NULL);
        }
        if (rpcConfig.getRegisterType() == RegisterType.NONE) {
            return RpcResponse.error(RpcResponse.ERROR_MSG_ID, RpcResponseStatus.REGISTRY_IS_NONE);
        }
        String protocol = url == null ? rpcConfig.getClient().getProtocol() : url.protocol();
        return invokeDiscovered(request, attributes, url, RpcProtocols.normalize(protocol));
    }

    /**
     * 发现调用只在确认未发送时切换实例，所有尝试共享首选实例的预算。
     */
    private RpcResponse invokeDiscovered(RpcRequest request, FilterAttributes attributes, RpcUrl url, String protocol) {
        String service = request.getServiceName();
        String version = RpcCallMetadata.version(request);
        SerializableType serialization = RpcCallMetadata.effectiveSerialization(
                protocol, RpcCallMetadata.serialization(request), rpcConfig.getSerializableType());
        Set<Host> excluded = new HashSet<>();
        InvocationDeadline deadline = null;
        RpcNotSentException failure = null;
        Host previous = null;
        int retries = 0;
        for (;;) {
            List<Node> eligible = DefaultServerNode.INSTANCE.availableNodes(service, rpcConfig, protocol, version, serialization);
            if (eligible.isEmpty() && excluded.isEmpty()) {
                eligible = DefaultServerNode.INSTANCE.reloadEmptyJdbcService(service, rpcConfig, protocol, version, serialization);
            }
            long now = System.nanoTime();
            List<Node> candidates = eligible.stream().filter(node -> !excluded.contains(node.getHost()))
                    .filter(node -> canSelect(key(service, protocol, node), now)).toList();
            Node node = DefaultServerNode.INSTANCE.select(service, rpcConfig.getLbType(), rpcConfig, protocol, candidates);
            if (node == null) {
                if (failure != null) {
                    throw failure;
                }
                throw new RpcNoProviderException("No available " + protocol + " provider for " + service
                        + " version=" + version + " serialization=" + serialization);
            }
            Host host = new Host(protocol + RpcProtocols.SCHEME_SEPARATOR + node.getHost().getAddress());
            InstanceKey key = key(service, protocol, node);
            if (deadline == null) {
                ServiceManagement policy = IntegratedFactory.getServiceManagement(service, host, rpcConfig);
                deadline = new InvocationDeadline(timeout(policy, attributes, url), host);
                if (policy.get(ServiceManagement::getRetryType, rpcConfig, E4jRpcConfig::getRetryType) == RetryType.BLOCK) {
                    retries = Math.min(DISCOVERY_RETRY_LIMIT, maxRetries(policy, attributes, url));
                }
            }
            if (!probeIfNeeded(request, protocol, host, key, deadline)) {
                excluded.add(node.getHost());
                continue;
            }
            if (previous != null) {
                log.info("RPC failover service={} version={} protocol={} serialization={} from={} to={}",
                        service, version, protocol, serialization, previous, host);
            }
            try {
                RpcResponse response = invokeAttempt(RpcProtocols.get(protocol), request, host, deadline,
                        previous == null ? RpcObserver.Kind.ATTEMPT : RpcObserver.Kind.FAILOVER);
                responseTimeouts.invalidate(key);
                return response.setCost(deadline.elapsedMillis());
            } catch (RpcNotSentException e) {
                suspend(key);
                if (retries-- <= 0 || deadline.isExpired()) {
                    throw e;
                }
                excluded.add(node.getHost());
                previous = host;
                failure = e;
            } catch (RpcTimeoutException e) {
                if (responseTimeouts.asMap().merge(key, 1, Integer::sum) >= RESPONSE_TIMEOUT_THRESHOLD) {
                    suspend(key);
                }
                throw e;
            } catch (RpcOutcomeUnknownException e) {
                // 已发送或结果未知时保留原异常，仅影响随后的路由。
                suspend(key);
                throw e;
            }
        }
    }

    /**
     * 直连保留既有同地址重试策略。
     */
    private RpcResponse invoke(RpcRequest request, Host host, FilterAttributes attributes, RpcUrl url) {
        RpcProtocol protocol = protocol(host);
        ServiceManagement policy = IntegratedFactory.getServiceManagement(request.getServiceName(), host, rpcConfig);
        long timeout = timeout(policy, attributes, url);
        int maxRetries = maxRetries(policy, attributes, url);
        RetryType retryType = policy.get(ServiceManagement::getRetryType, rpcConfig, E4jRpcConfig::getRetryType);
        InvocationDeadline deadline = new InvocationDeadline(timeout, host);
        for (int attempt = 0; ; attempt++) {
            try {
                return invokeAttempt(protocol, request, host, deadline,
                        attempt == 0 ? RpcObserver.Kind.ATTEMPT : RpcObserver.Kind.RETRY).setCost(deadline.elapsedMillis());
            } catch (RpcNotSentException e) {
                if (retryType != RetryType.BLOCK || attempt >= maxRetries) {
                    throw e;
                }
            }
        }
    }

    /**
     * 执行一次有剩余预算的传输尝试，并记录对应的尝试类型。
     *
     * @param protocol 已选择的传输协议
     * @param request 业务调用请求
     * @param host 本次尝试的目标地址
     * @param deadline 同一次逻辑调用共享的截止时间
     * @param kind 首次尝试、同址重试或故障转移
     * @return 本次传输返回的 RPC 响应
     */
    private RpcResponse invokeAttempt(RpcProtocol protocol, RpcRequest request, Host host,
                                      InvocationDeadline deadline, RpcObserver.Kind kind) {
        return RpcObserver.measure(rpcConfig.getObserver(), request, request.getServiceName(), null, kind,
                () -> protocol.invoke(this, request, host, deadline.remainingMillis()));
    }

    /**
     * 按实例治理、URL 或旧代理参数、客户端配置计算重试次数。
     */
    private int maxRetries(ServiceManagement policy, FilterAttributes attributes, RpcUrl url) {
        return policy.get(ServiceManagement::getInvokeRetryMaxCount, rpcConfig, config -> {
            if (url != null && url.retryMaxCount() != null) {
                return url.retryMaxCount();
            }
            return attributes != null && attributes.getInvokeRetryMaxCount() != null
                    ? attributes.getInvokeRetryMaxCount() : config.getInvokeRetryMaxCount();
        });
    }

    /**
     * 连接冷却期届满后仅放行一个线程探测，探测成功才恢复流量。
     */
    private boolean probeIfNeeded(RpcRequest request, String protocol, Host host, InstanceKey key,
                                  InvocationDeadline deadline) {
        Long until = suspended.getIfPresent(key);
        if (until == null) {
            return true;
        }
        if (System.nanoTime() < until || !suspended.asMap().replace(key, until, Long.MAX_VALUE)) {
            return false;
        }
        try {
            RpcRequest echo = new RpcRequest();
            echo.setServiceName(request.getServiceName());
            echo.serverHandler(RpcCallMetadata.ECHO);
            RpcCallMetadata.apply(echo, RpcCallMetadata.version(request), RpcCallMetadata.serialization(request));
            RpcResponse response = RpcProtocols.get(protocol).invoke(this, echo, host, Math.min(ECHO_TIMEOUT_MILLIS, deadline.remainingMillis()));
            if (response.getResult() instanceof String result && result.startsWith(EchoServerHandler.ACK)) {
                suspended.asMap().remove(key, Long.MAX_VALUE);
                return true;
            }
        } catch (RuntimeException e) {
            log.debug("RPC echo probe failed service={} protocol={} instance={}", key.service(), key.protocol(), host, e);
        }
        suspend(key);
        return false;
    }

    /**
     * 判断实例当前是否可以调用或参加半开探测。
     */
    private boolean canSelect(InstanceKey key, long now) {
        Long until = suspended.getIfPresent(key);
        return until == null || now >= until;
    }

    /**
     * 局部摘除实例，不影响其他消费者及注册中心健康状态。
     */
    private void suspend(InstanceKey key) {
        responseTimeouts.invalidate(key);
        suspended.put(key, System.nanoTime() + SUSPEND_NANOS);
        log.debug("RPC instance suspended service={} protocol={} instance={}", key.service(), key.protocol(), key.host());
    }

    /**
     * 使用启动时间区分同地址重新启动的服务进程。
     */
    private InstanceKey key(String service, String protocol, Node node) {
        var heartbeat = node.getNodeHeartbeatInfo();
        return new InstanceKey(service, protocol, node.getHost(), heartbeat == null ? 0 : heartbeat.getStartupTime());
    }

    /**
     * 本地摘除键。
     *
     * @param service 服务名
     * @param protocol 调用协议
     * @param host 网络地址
     * @param startupTime 远端启动时间
     */
    private record InstanceKey(String service, String protocol, Host host, long startupTime) {
    }

    /**
     * 按治理策略、引用配置、全局配置取调用总预算。
     */
    private long timeout(ServiceManagement policy, FilterAttributes attributes, RpcUrl url) {
        long timeout = policy.get(ServiceManagement::getInvokeTimeOutMillis, rpcConfig,
                config -> url != null && url.timeoutMillis() > 0 ? url.timeoutMillis()
                        : attributes != null && attributes.getTimeOut() > 0
                        ? attributes.getTimeOut() : config.getClient().getInvokeTimeOutMillis());
        if (timeout <= 0) {
            throw new RpcException("RPC invoke timeout must be positive");
        }
        return timeout;
    }

    /**
     * 从显式地址或全局配置选择传输协议。
     */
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
                throw new RpcNotSentException("RPC connect budget expired for " + host, null);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RpcException("Interrupted while connecting to " + host, e);
        }
        if (!connection.isSuccess()) {
            throw new RpcNotSentException("Cannot connect to " + host, connection.cause());
        }
        Channel channel = connection.channel();
        Transport transport = encodeRequest(request);
        long msgId = transport.getMsgId();
        ResFuture future = new ResFuture(msgId, deadline.remainingMillis());
        ChannelFutureListener closed = ignored -> future.fail(
                new RpcOutcomeUnknownException("RPC connection closed before the response from " + host, null));
        channel.closeFuture().addListener(closed);
        try {
            channel.writeAndFlush(transport).addListener(write -> {
                if (!write.isSuccess()) {
                    future.fail(write.cause());
                }
            });
            RpcResponse response = future.waitResponse();
            if (!future.isSendOk()) {
                throw new RpcOutcomeUnknownException("Easy4j RPC write failed for " + host, future.getCause()).setMsgId(msgId);
            }
            if (response == null) {
                throw new RpcTimeoutException(host.getAddress(), timeoutMillis).setMsgId(msgId);
            }
            return response;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RpcOutcomeUnknownException("Interrupted while calling " + host, e).setMsgId(msgId);
        } finally {
            channel.closeFuture().removeListener(closed);
            future.remove();
        }
    }

    /**
     * 使用默认预算异步发送 Easy4j 帧。
     */
    public ChannelFuture sendEasy4jAsync(RpcRequest request, Host host) {
        return sendEasy4jAsync(request, host, rpcConfig.getClient().getInvokeTimeOutMillis());
    }

    /**
     * 使用本次剩余预算异步发送 Easy4j 帧。
     */
    public ChannelFuture sendEasy4jAsync(RpcRequest request, Host host, long timeoutMillis) {
        InvocationDeadline deadline = new InvocationDeadline(timeoutMillis, host);
        Transport transport = encodeRequest(request);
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

    /**
     * 向指定实例异步发送请求。
     */
    public ChannelFuture sendRequestASync(RpcRequest request, Host host) {
        return sendRequestASync(request, host, null, null);
    }

    /**
     * 异步发送沿用引用预算，完成回调只记录发送结果。
     *
     * @param request 本次调用请求
     * @param host 目标实例地址
     * @param attributes 旧版代理配置，可为空
     * @param url 已解析的引用配置，可为空
     * @return 原协议提供的发送结果
     */
    private ChannelFuture sendRequestASync(RpcRequest request, Host host, FilterAttributes attributes, RpcUrl url) {
        RpcCallMetadata.ensure(request);
        ServiceManagement policy = IntegratedFactory.getServiceManagement(request.getServiceName(), host, rpcConfig);
        RpcProtocol protocol = protocol(host);
        long timeout = timeout(policy, attributes, url);
        RpcObserver observer = rpcConfig.getObserver();
        if (observer == RpcObserver.NONE || request.mayBeHandler()) {
            return protocol.sendAsync(this, request, host, timeout);
        }
        String service = request.getServiceName();
        long start = System.nanoTime();
        try {
            ChannelFuture future = protocol.sendAsync(this, request, host, timeout);
            future.addListener(sent -> RpcObserver.publish(observer, service, null, RpcObserver.Kind.SEND,
                    sent.isSuccess() ? RpcObserver.Result.SUCCESS : RpcObserver.classify(null, sent.cause()),
                    System.nanoTime() - start));
            return future;
        } catch (RuntimeException e) {
            RpcObserver.publish(observer, service, null, RpcObserver.Kind.SEND, RpcObserver.classify(null, e),
                    System.nanoTime() - start);
            throw e;
        }
    }

    /**
     * 按请求附件广播到所有匹配实例。
     */
    public boolean sendRequestBroadCast(RpcRequest request) {
        return sendRequestBroadCast(request, null);
    }

    /**
     * 兼容旧的广播调用入口。
     */
    boolean sendRequestBroadCast(RpcRequest request, FilterAttributes attributes) {
        return sendRequestBroadCast(request, attributes, null);
    }

    /**
     * 广播使用引用的协议、版本和序列化条件筛选所有实例。
     */
    boolean sendRequestBroadCast(RpcRequest request, FilterAttributes attributes, RpcUrl url) {
        boolean broadcast = url == null ? request.matchAttachment(CommonConstant.IS_BROAD_CAST, SP.TRUE) : url.broadcast();
        if (!broadcast || rpcConfig.getRegisterType() == RegisterType.NONE) {
            return false;
        }
        boolean async = url == null ? request.matchAttachment(CommonConstant.IS_BROAD_CAST_ASYNC, SP.TRUE) : url.broadcastAsync();
        String protocol = RpcProtocols.normalize(url == null ? rpcConfig.getClient().getProtocol() : url.protocol());
        List<Node> nodes = DefaultServerNode.INSTANCE.availableNodes(request.getServiceName(), rpcConfig, protocol,
                RpcCallMetadata.version(request), RpcCallMetadata.effectiveSerialization(
                        protocol, RpcCallMetadata.serialization(request), rpcConfig.getSerializableType()));
        for (Node node : nodes) {
            if (!canSelect(key(request.getServiceName(), protocol, node), System.nanoTime())) {
                continue;
            }
            Host host = new Host(protocol + RpcProtocols.SCHEME_SEPARATOR + node.getHost().getAddress());
            try {
                if (async) {
                    sendRequestASync(request, host, attributes, url).addListener(future -> {
                        if (!future.isSuccess()) {
                            log.warn("RPC broadcast to {} failed", host, future.cause());
                        }
                    });
                } else {
                    invoke(request, host, attributes, url);
                }
            } catch (RuntimeException e) {
                log.warn("RPC broadcast to {} failed", host, e);
            }
        }
        return true;
    }

    /**
     * V1 调用统一写入序列化标识、目标版本及客户端包版本。
     */
    private Transport encodeRequest(RpcRequest request) {
        SerializableType type = RpcCallMetadata.serialization(request);
        RpcCallMetadata.ensure(request);
        SerializableType selected = type == null ? rpcConfig.getSerializableType() : type;
        byte[] body = CallFrame.request(request, selected, SerializableFactory.get(selected).serializable(request));
        if (body.length > Codec.MAX_BODY_LENGTH) {
            throw new RpcException("RPC request exceeds the maximum frame size");
        }
        return Transport.of(FrameType.CALL_REQUEST, body);
    }
}
