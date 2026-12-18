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
package io.github.lbkones.rpc.server.handlers;

import io.github.lbkones.rpc.monitor.RpcObserver;

import io.github.lbkones.rpc.codec.CallFrame;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import io.github.lbkones.rpc.server.RpcServer;
import io.netty.channel.*;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.RejectedExecutionException;

/**
 * 处理服务端响应
 *
 * @author bokun
 * @since 2.0.1
 */
@ChannelHandler.Sharable
@Slf4j
public class RpcServerHandler extends ChannelInboundHandlerAdapter {
    public final RpcServer rpcServer;


    public RpcServerHandler(RpcServer rpcServer) {
        this.rpcServer = rpcServer;

    }

    /**
     * 通道接受到消息,注意消息的类型
     *
     * @param ctx channel 上下文
     * @param msg 解码出来的消息
     * @throws Exception
     */
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        Transport transport = (Transport) msg;
        long msgId = transport.getMsgId();
        byte frameType = transport.getFrameType();
        FrameType type = FrameType.getByFrameType(frameType);
        if (type == FrameType.REQUEST_HEART) {
            write(ctx, Transport.of(FrameType.RESPONSE_HEART).setMsgId(msgId));
            return;
        }
        if (type != FrameType.CALL_REQUEST) {
            super.channelRead(ctx, msg);
            return;
        }
        try {
            rpcServer.getExecutorService().execute(() -> invoke(ctx, transport));
        } catch (RejectedExecutionException e) {
            fail(ctx, msgId, RpcResponseStatus.RESOURCE_EXHAUSTED, "RPC executor is full");
        }
    }

    /**
     * 校验调用前缀和序列化策略后才解码业务负载。
     */
    private void invoke(ChannelHandlerContext ctx, Transport transport) {
        long msgId = transport.getMsgId();
        SerializableType type;
        RpcRequest request;
        try {
            CallFrame.Request frame = CallFrame.readRequest(transport.getBody());
            type = frame.serialization();
            if (type == null || !rpcServer.getServerConfig().getServer().getSerializations().contains(type)) {
                fail(ctx, msgId, RpcResponseStatus.UNSUPPORTED_SERIALIZATION,
                        "RPC provider does not support serialization " + type);
                return;
            }
            request = SerializableFactory.get(type).deserializable(frame.payload(), RpcRequest.class);
            if (request == null || request.getAttachment() == null) {
                throw new IllegalArgumentException("Missing RPC request");
            }
            RpcCallMetadata.fromWire(request, frame.serviceVersion(), frame.clientVersion(), type);
        } catch (RuntimeException e) {
            log.debug("Unable to decode RPC request {}", msgId, e);
            fail(ctx, msgId, RpcResponseStatus.DECODE_ERROR, "Cannot decode RPC request");
            return;
        }
        try {
            if (log.isDebugEnabled()) {
                log.debug("RPC request {} service={} version={} clientRpcVersion={}", msgId, request.getServiceName(),
                        RpcCallMetadata.version(request), RpcCallMetadata.clientVersion(request));
            }
            RpcResponse result = rpcServer.invokeEasy4j(request, transport, type == SerializableType.JACKSON);
            byte[] payload = CallFrame.response(type, SerializableFactory.get(type).serializable(result));
            write(ctx, Transport.of(FrameType.CALL_RESPONSE, payload).setMsgId(msgId));
        } catch (RuntimeException e) {
            log.debug("RPC request {} failed", msgId, e);
            fail(ctx, msgId, RpcResponseStatus.SERVER_ERROR, "RPC invocation failed");
        }
    }

    /**
     * 记录报文级失败并返回固定 JSON 错误帧，客户端可独立于选定序列化器解码。
     *
     * @param context 当前 RPC 连接
     * @param msgId 与原请求关联的消息编号
     * @param status 已判定的协议错误状态
     * @param message 需要返回给调用方的诊断摘要
     */
    private void fail(ChannelHandlerContext context, long msgId, RpcResponseStatus status, String message) {
        RpcResponse response = RpcResponse.error(msgId, status, message);
        rpcServer.observeTransportFailure(RpcObserver.classify(response, null));
        byte[] payload = SerializableFactory.getJackson().serializable(response);
        write(context, Transport.of(FrameType.CALL_ERROR, payload).setMsgId(msgId));
    }

    /**
     * 在活动连接上写入完整响应，并记录业务响应无处投递或写入失败的事件。
     *
     * @param ctx 当前 RPC 连接
     * @param transport 待发送的调用响应或心跳帧
     */
    private void write(ChannelHandlerContext ctx, Transport transport) {
        boolean call = transport.getFrameType() != FrameType.RESPONSE_HEART.getFrameType();
        if (ctx.channel().isActive()) {
            ctx.writeAndFlush(transport).addListener((ChannelFutureListener) future -> {
                if (!future.isSuccess()) {
                    if (call) {
                        rpcServer.observeTransportFailure(RpcObserver.Result.WRITE_FAILURE);
                    }
                    log.debug("Unable to write RPC response {}", transport.getMsgId(), future.cause());
                }
            });
        } else if (call) {
            rpcServer.observeTransportFailure(RpcObserver.Result.WRITE_FAILURE);
        }
    }

    /**
     * 发生异常
     *
     * @param ctx   channel 上下文
     * @param cause 异常信息
     */
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.debug("Failed to receive Easy4j RPC frame", cause);
        if (cause instanceof RpcException error) {
            fail(ctx, error.getMsgId(), RpcResponseStatus.DECODE_ERROR, "Cannot decode RPC frame");
        } else {
            ctx.close();
        }
    }
}
