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
package io.github.lbkones.rpc.protocol;

import io.github.lbkones.rpc.monitor.RpcObserver;

import io.github.lbkones.rpc.client.RpcClient;
import io.github.lbkones.rpc.client.InvocationDeadline;
import io.github.lbkones.rpc.exception.RpcNotSentException;
import io.github.lbkones.rpc.exception.RpcOutcomeUnknownException;
import io.github.lbkones.rpc.codec.Codec;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.enums.SerializableType;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.exception.RpcTimeoutException;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.Host;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.*;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.Promise;

import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;

/**
 * HTTP/1.1 RPC 传输，通过 {@code POST /rpc} 收发 JSON 请求和响应。
 * 服务端只允许调用已导出的契约方法，请求聚合后交给 RPC 执行线程池。客户端每次调用建立一个 HTTP 连接，处理完响应或失败后关闭。
 */
@Slf4j
public class HttpRpcProtocol implements RpcProtocol {
    /**
     * HTTP 帧采用扩展调用元数据格式时，客户端和服务端交换的标记值。
     */
    private static final String CALL_METADATA_V1 = "1";

    public static final String PATH = "/rpc";
    private static final String JSON = "application/json";

    /**
     * 标记 V1 HTTP 调用使用外层信封，避免旧服务端执行默认版本的方法。
     */
    private static final String CALL_HEADER = "Easy4j-Call-Metadata";

    /**
     * 尚未进入写请求阶段。
     */
    private static final int CONNECTING = 0;

    /**
     * 已经将发送权交给 Netty 写入流程。
     */
    private static final int WRITE_CLAIMED = 1;

    /**
     * 超时线程先取得发送权，连接回调不得写出请求。
     */
    private static final int CANCELLED = 2;
    private static final String[] METHODS = {"POST ", "GET ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "PATCH "};

    @Override
    public String name() {
        return RpcProtocols.HTTP;
    }

    @Override
    public Match match(ByteBuf input) {
        boolean needMore = false;
        for (String method : METHODS) {
            int checked = Math.min(method.length(), input.readableBytes());
            int i = 0;
            while (i < checked && input.getByte(input.readerIndex() + i) == method.charAt(i)) {
                i++;
            }
            if (i == method.length()) {
                return Match.MATCH;
            }
            needMore |= i == checked;
        }
        return needMore ? Match.NEED_MORE : Match.REJECT;
    }

    @Override
    public void configureServer(ChannelPipeline pipeline, RpcServer server) {
        pipeline.addLast(new HttpServerCodec());
        pipeline.addLast(new HttpObjectAggregator(Codec.MAX_BODY_LENGTH));
        pipeline.addLast(new SimpleChannelInboundHandler<FullHttpRequest>() {
            @Override
            protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest message) {
                if (handling) {
                    return;
                }
                handling = true;
                if (!message.decoderResult().isSuccess()) {
                    reply(ctx, null, HttpResponseStatus.BAD_REQUEST, null);
                } else if (!PATH.equals(message.uri())) {
                    reply(ctx, null, HttpResponseStatus.NOT_FOUND, null);
                } else if (!HttpMethod.POST.equals(message.method())) {
                    reply(ctx, null, HttpResponseStatus.METHOD_NOT_ALLOWED, null);
                } else if (!isJson(message)) {
                    reply(ctx, null, HttpResponseStatus.UNSUPPORTED_MEDIA_TYPE, null);
                } else if (!message.content().isReadable()) {
                    reply(ctx, null, HttpResponseStatus.BAD_REQUEST, null);
                } else {
                    byte[] body = ByteBufUtil.getBytes(message.content());
                    boolean extended = CALL_METADATA_V1.equals(message.headers().get(CALL_HEADER));
                    try {
                        server.getExecutorService().execute(() -> process(ctx, server, body, extended));
                    } catch (RejectedExecutionException e) {
                        server.observeTransportFailure(RpcObserver.Result.REJECTED);
                        reply(ctx, server, HttpResponseStatus.SERVICE_UNAVAILABLE,
                                RpcResponse.error(0, RpcResponseStatus.RESOURCE_EXHAUSTED));
                    }
                }
            }

            private boolean handling;

            @Override
            public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                ctx.close();
            }
        });
    }

    private boolean isJson(FullHttpRequest request) {
        CharSequence mime = HttpUtil.getMimeType(request);
        return mime != null && JSON.equalsIgnoreCase(mime.toString());
    }

    /**
     * HTTP 端点兼容原有 JSON 请求，并校验带元数据的调用信封。
     */
    private void process(ChannelHandlerContext context, RpcServer server, byte[] body, boolean extended) {
        RpcRequest request;
        try {
            request = extended ? SerializableFactory.getJackson().deserializable(body, HttpCall.class).call()
                    : SerializableFactory.getJackson().deserializable(body, RpcRequest.class);
            if (request == null || request.getAttachment() == null) {
                throw new IllegalArgumentException("Missing RPC request");
            }
        } catch (RuntimeException e) {
            server.observeTransportFailure(RpcObserver.Result.DECODE);
            reply(context, server, HttpResponseStatus.BAD_REQUEST, RpcResponse.error(0, RpcResponseStatus.DECODE_ERROR));
            return;
        }

        Transport transport = Transport.of(FrameType.CALL_REQUEST, body);
        RpcServer observer = request.mayBeHandler() ? null : server;
        try {
            SerializableType type = RpcCallMetadata.serialization(request);
            if (type != null && type != SerializableType.JACKSON) {
                reply(context, observer, HttpResponseStatus.OK, RpcResponse.error(transport.getMsgId(),
                        RpcResponseStatus.UNSUPPORTED_SERIALIZATION, "HTTP RPC requires jackson serialization"));
                return;
            }
            log.debug("HTTP RPC request {} service={} version={} clientRpcVersion={}", transport.getMsgId(),
                    request.getServiceName(), RpcCallMetadata.version(request), RpcCallMetadata.clientVersion(request));
            RpcResponse response = server.invokeHttp(request, transport);
            reply(context, observer, HttpResponseStatus.OK, response);
        } catch (RuntimeException e) {
            reply(context, observer, HttpResponseStatus.INTERNAL_SERVER_ERROR,
                    RpcResponse.error(transport.getMsgId(), RpcResponseStatus.SERVER_ERROR));
        }
    }

    /**
     * 写入 HTTP 响应并在写入完成后关闭连接。对已确认的 RPC 请求记录写入失败。
     *
     * @param context 当前 HTTP 连接
     * @param server 当前 RPC 服务端，普通 HTTP 请求及探活时为空
     * @param status HTTP 响应状态
     * @param response RPC 响应，允许为空
     */
    private void reply(ChannelHandlerContext context, RpcServer server, HttpResponseStatus status, RpcResponse response) {
        if (!context.channel().isActive()) {
            if (server != null) {
                server.observeTransportFailure(RpcObserver.Result.WRITE_FAILURE);
            }
            return;
        }
        byte[] body = response == null ? new byte[0] : SerializableFactory.getJackson().serializable(response);
        if (body.length > Codec.MAX_BODY_LENGTH) {
            status = HttpResponseStatus.INTERNAL_SERVER_ERROR;
            body = SerializableFactory.getJackson().serializable(RpcResponse.error(0, RpcResponseStatus.SERVER_ERROR));
        }
        FullHttpResponse message = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(body));
        message.headers().set(HttpHeaderNames.CONTENT_TYPE, JSON).set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
        HttpUtil.setContentLength(message, body.length);
        if (status.equals(HttpResponseStatus.METHOD_NOT_ALLOWED)) {
            message.headers().set(HttpHeaderNames.ALLOW, HttpMethod.POST.name());
        }
        var write = context.writeAndFlush(message);
        if (server != null) {
            write.addListener(future -> {
                if (!future.isSuccess()) {
                    server.observeTransportFailure(RpcObserver.Result.WRITE_FAILURE);
                }
            });
        }
        write.addListener(ChannelFutureListener.CLOSE);
    }

    @Override
    public RpcResponse invoke(RpcClient client, RpcRequest request, Host host, long timeoutMillis) {
        InvocationDeadline deadline = new InvocationDeadline(timeoutMillis, host);
        Exchange exchange = exchange(client, request, host, deadline);
        try {
            if (!exchange.response.await(deadline.remainingMillis())) {
                throw timeoutFailure(host, deadline, exchange.sendState);
            }
            if (!exchange.response.isSuccess()) {
                throw failure(host, exchange.response.cause());
            }
            return exchange.response.getNow();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RpcOutcomeUnknownException("Interrupted while calling " + host, e);
        } finally {
            exchange.channel.close();
        }
    }

    @Override
    public ChannelFuture sendAsync(RpcClient client, RpcRequest request, Host host, long timeoutMillis) {
        InvocationDeadline deadline = new InvocationDeadline(timeoutMillis, host);
        Exchange exchange = exchange(client, request, host, deadline);
        var result = exchange.channel.newPromise();
        exchange.response.addListener(future -> {
            if (future.isSuccess()) {
                result.trySuccess();
            } else {
                result.tryFailure(failure(host, future.cause()));
            }
            exchange.channel.close();
        });
        return result;
    }

    /**
     * 建立单次 HTTP 请求交换。连接、写入和响应由 Netty 异步完成，超时和连接关闭也会结束响应 Promise。
     */
    private Exchange exchange(RpcClient client, RpcRequest request, Host host, InvocationDeadline deadline) {
        SerializableType serialization = RpcCallMetadata.serialization(request);
        if (serialization != null && serialization != SerializableType.JACKSON) {
            throw new RpcException("HTTP RPC requires jackson serialization");
        }
        RpcCallMetadata.apply(request, RpcCallMetadata.version(request), serialization);
        boolean extended = serialization != null || !RpcCallMetadata.DEFAULT_VERSION.equals(RpcCallMetadata.version(request));
        byte[] body = SerializableFactory.getJackson().serializable(extended ? new HttpCall(request) : request);
        if (body.length > Codec.MAX_BODY_LENGTH) {
            throw new RpcException("HTTP RPC request exceeds " + Codec.MAX_BODY_LENGTH + " bytes");
        }
        var loop = client.getWorkerGroup().next();
        Promise<RpcResponse> response = loop.newPromise();
        Bootstrap bootstrap = new Bootstrap().group(loop)
                .channel(client.getMainClientChannel())
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS,
                        Math.toIntExact(Math.min(client.getRpcConfig().getClient().getConnectTimeOutMillis(), deadline.remainingMillis())))
                .handler(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel channel) {
                        channel.pipeline().addLast(new HttpClientCodec(), new HttpObjectAggregator(Codec.MAX_BODY_LENGTH));
                        channel.pipeline().addLast(new SimpleChannelInboundHandler<FullHttpResponse>() {
                            @Override
                            protected void channelRead0(ChannelHandlerContext context, FullHttpResponse message) {
                                try {
                                    if (!message.decoderResult().isSuccess() || !message.status().equals(HttpResponseStatus.OK)) {
                                        throw new RpcException("HTTP RPC returned " + message.status());
                                    }
                                    RpcResponse rpc = SerializableFactory.getJackson().deserializable(
                                            ByteBufUtil.getBytes(message.content()), RpcResponse.class);
                                    response.trySuccess(rpc.setJsonResult(true));
                                } catch (RuntimeException e) {
                                    response.tryFailure(e);
                                }
                            }

                            @Override
                            public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                                response.tryFailure(cause);
                                ctx.close();
                            }
                        });
                    }
                });
        long remaining = deadline.remainingMillis();
        ChannelFuture connect = bootstrap.connect(InetSocketAddress.createUnresolved(host.getIp(), host.getPort()));
        Channel channel = connect.channel();
        AtomicInteger sendState = new AtomicInteger(CONNECTING);
        Future<?> timeout = loop.schedule(() -> response.tryFailure(timeoutFailure(host, deadline, sendState)),
                remaining, TimeUnit.MILLISECONDS);
        response.addListener(future -> timeout.cancel(false));

        connect.addListener((ChannelFutureListener) future -> {
            if (!future.isSuccess()) {
                response.tryFailure(new RpcNotSentException("Cannot connect to " + host, future.cause()));
                return;
            }
            if (response.isDone() || deadline.isExpired() || !sendState.compareAndSet(CONNECTING, WRITE_CLAIMED)) {
                response.tryFailure(timeoutFailure(host, deadline, sendState));
                channel.close();
                return;
            }
            channel.closeFuture().addListener(closed ->
                    response.tryFailure(new RpcOutcomeUnknownException("HTTP RPC connection closed before the response", null)));
            FullHttpRequest message = new DefaultFullHttpRequest(
                    HttpVersion.HTTP_1_1, HttpMethod.POST, PATH, Unpooled.wrappedBuffer(body));
            message.headers().set(HttpHeaderNames.HOST, host.getAddress())
                    .set(HttpHeaderNames.CONTENT_TYPE, JSON).set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
            if (extended) {
                message.headers().set(CALL_HEADER, CALL_METADATA_V1);
            }
            HttpUtil.setContentLength(message, body.length);
            channel.writeAndFlush(message).addListener(write -> {
                if (!write.isSuccess()) {
                    response.tryFailure(new RpcOutcomeUnknownException("Cannot send HTTP RPC to " + host, write.cause()));
                }
            });
        });
        return new Exchange(channel, response, sendState);
    }

    /**
     * 只有成功阻止连接回调写入后，才将超时归类为明确未发送。
     */
    private RpcException timeoutFailure(Host host, InvocationDeadline deadline, AtomicInteger sendState) {
        if (sendState.compareAndSet(CONNECTING, CANCELLED) || sendState.get() == CANCELLED) {
            return new RpcNotSentException("HTTP RPC connect budget expired for " + host, null);
        }
        return new RpcTimeoutException(host.getAddress(), deadline.totalMillis());
    }

    private RpcException failure(Host host, Throwable cause) {
        if (cause instanceof RpcNotSentException || cause instanceof RpcTimeoutException
                || cause instanceof RpcOutcomeUnknownException) {
            return (RpcException) cause;
        }
        return new RpcOutcomeUnknownException("HTTP RPC response failed for " + host, cause);
    }

    /**
     * HTTP 扩展调用信封，顶层不含旧入口可分发的业务字段。
     */
    private record HttpCall(RpcRequest call) {
    }

    /**
     * 一次 HTTP 交换的通道、响应及发送阶段。
     */
    private static class Exchange {
        /**
         * 负责写请求与读响应的通道。
         */
        final Channel channel;

        /**
         * 响应或失败结果。
         */
        final Promise<RpcResponse> response;

        /**
         * 和超时线程协调的写出状态。
         */
        final AtomicInteger sendState;

        /**
         * 创建交换并共享发送状态。
         */
        Exchange(Channel channel, Promise<RpcResponse> response, AtomicInteger sendState) {
            this.channel = channel;
            this.response = response;
            this.sendState = sendState;
        }
    }
}
