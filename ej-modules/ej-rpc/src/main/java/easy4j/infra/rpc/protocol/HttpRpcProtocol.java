package easy4j.infra.rpc.protocol;

import easy4j.infra.rpc.client.RpcClient;
import easy4j.infra.rpc.client.InvocationDeadline;
import easy4j.infra.rpc.exception.RpcNotSentException;
import easy4j.infra.rpc.exception.RpcOutcomeUnknownException;
import easy4j.infra.rpc.codec.Codec;
import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.domain.Transport;
import easy4j.infra.rpc.enums.FrameType;
import easy4j.infra.rpc.enums.RpcResponseStatus;
import easy4j.infra.rpc.exception.RpcException;
import easy4j.infra.rpc.exception.RpcTimeoutException;
import easy4j.infra.rpc.serializable.SerializableFactory;
import easy4j.infra.rpc.server.RpcServer;
import easy4j.infra.rpc.utils.Host;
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
public class HttpRpcProtocol implements RpcProtocol {
    public static final String PATH = "/rpc";
    private static final String JSON = "application/json";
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
                    reply(ctx, HttpResponseStatus.BAD_REQUEST, null);
                } else if (!PATH.equals(message.uri())) {
                    reply(ctx, HttpResponseStatus.NOT_FOUND, null);
                } else if (!HttpMethod.POST.equals(message.method())) {
                    reply(ctx, HttpResponseStatus.METHOD_NOT_ALLOWED, null);
                } else if (!isJson(message)) {
                    reply(ctx, HttpResponseStatus.UNSUPPORTED_MEDIA_TYPE, null);
                } else if (!message.content().isReadable()) {
                    reply(ctx, HttpResponseStatus.BAD_REQUEST, null);
                } else {
                    byte[] body = ByteBufUtil.getBytes(message.content());
                    try {
                        server.getExecutorService().execute(() -> process(ctx, server, body));
                    } catch (RejectedExecutionException e) {
                        reply(ctx, HttpResponseStatus.SERVICE_UNAVAILABLE,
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

    private void process(ChannelHandlerContext context, RpcServer server, byte[] body) {
        RpcRequest request;
        try {
            request = SerializableFactory.getJackson().deserializable(body, RpcRequest.class);
            if (request == null || request.getAttachment() == null) {
                throw new IllegalArgumentException("Missing RPC request");
            }
        } catch (RuntimeException e) {
            reply(context, HttpResponseStatus.BAD_REQUEST, RpcResponse.error(0, RpcResponseStatus.DECODE_ERROR));
            return;
        }

        Transport transport = Transport.of(FrameType.REQUEST, body);
        try {
            RpcResponse response = server.invokeHttp(request, transport);
            reply(context, HttpResponseStatus.OK, response);
        } catch (RuntimeException e) {
            reply(context, HttpResponseStatus.INTERNAL_SERVER_ERROR,
                    RpcResponse.error(transport.getMsgId(), RpcResponseStatus.SERVER_ERROR));
        }
    }

    private void reply(ChannelHandlerContext context, HttpResponseStatus status, RpcResponse response) {
        if (!context.channel().isActive()) {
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
        context.writeAndFlush(message).addListener(ChannelFutureListener.CLOSE);
    }

    @Override
    public RpcResponse invoke(RpcClient client, RpcRequest request, Host host, long timeoutMillis) {
        InvocationDeadline deadline = new InvocationDeadline(timeoutMillis, host);
        Exchange exchange = exchange(client, request, host, deadline);
        try {
            if (!exchange.response.await(deadline.remainingMillis())) {
                throw new RpcTimeoutException(host.getAddress(), timeoutMillis);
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
        byte[] body = SerializableFactory.getJackson().serializable(request);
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
        Future<?> timeout = loop.schedule(() -> response.tryFailure(new RpcTimeoutException(host.getAddress(), deadline.totalMillis())),
                remaining, TimeUnit.MILLISECONDS);
        response.addListener(future -> timeout.cancel(false));

        connect.addListener((ChannelFutureListener) future -> {
            if (!future.isSuccess()) {
                response.tryFailure(new RpcNotSentException("Cannot connect to " + host, future.cause()));
                return;
            }
            if (response.isDone() || deadline.isExpired()) {
                response.tryFailure(new RpcTimeoutException(host.getAddress(), deadline.totalMillis()));
                channel.close();
                return;
            }
            channel.closeFuture().addListener(closed ->
                    response.tryFailure(new RpcOutcomeUnknownException("HTTP RPC connection closed before the response", null)));
            FullHttpRequest message = new DefaultFullHttpRequest(
                    HttpVersion.HTTP_1_1, HttpMethod.POST, PATH, Unpooled.wrappedBuffer(body));
            message.headers().set(HttpHeaderNames.HOST, host.getAddress())
                    .set(HttpHeaderNames.CONTENT_TYPE, JSON).set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
            HttpUtil.setContentLength(message, body.length);
            channel.writeAndFlush(message).addListener(write -> {
                if (!write.isSuccess()) {
                    response.tryFailure(new RpcOutcomeUnknownException("Cannot send HTTP RPC to " + host, write.cause()));
                }
            });
        });
        return new Exchange(channel, response);
    }

    private RpcException failure(Host host, Throwable cause) {
        if (cause instanceof RpcNotSentException || cause instanceof RpcTimeoutException
                || cause instanceof RpcOutcomeUnknownException) {
            return (RpcException) cause;
        }
        return new RpcOutcomeUnknownException("HTTP RPC response failed for " + host, cause);
    }

    private static class Exchange {
        final Channel channel;
        final Promise<RpcResponse> response;

        Exchange(Channel channel, Promise<RpcResponse> response) {
            this.channel = channel;
            this.response = response;
        }
    }
}
