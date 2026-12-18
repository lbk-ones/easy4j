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


import io.github.lbkones.rpc.codec.CallFrame;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.FrameType;
import io.github.lbkones.rpc.exception.DecodeRpcException;
import io.github.lbkones.rpc.serializable.ISerializable;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import io.netty.channel.*;

import lombok.extern.slf4j.Slf4j;


/**
 * rpc客户端 入栈处理器
 *
 * @author bokun
 * @since 2.0.1
 */
@ChannelHandler.Sharable
@Slf4j
public class RpcClientHandler extends ChannelDuplexHandler {

    /**
     * 根据 V1 帧类型选择解码器，并按请求 ID 完成同步等待。
     *
     * @param ctx 当前通道的入站处理上下文
     * @param msg 已解出的完整 RPC 传输帧
     */
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        Transport msg1 = (Transport) msg;
        FrameType frameType = FrameType.getByFrameType(msg1.getFrameType());
        if (frameType != FrameType.CALL_RESPONSE && frameType != FrameType.CALL_ERROR) {
            return;
        }
        byte[] body = msg1.getBody();
        if (body == null || body.length == 0) {
            return;
        }
        try {
            SerializableType type = frameType == FrameType.CALL_ERROR
                    ? SerializableType.JACKSON : CallFrame.responseType(body);
            ISerializable serializer = SerializableFactory.get(type);
            byte[] payload = frameType == FrameType.CALL_RESPONSE ? CallFrame.responsePayload(body) : body;
            RpcResponse response = serializer.deserializable(payload, RpcResponse.class)
                    .setJsonResult(type == SerializableType.JACKSON);
            long msgId = msg1.getMsgId();
            ResFuture future = ResFuture.getFuture(msgId);
            if (null == future) {
                log.debug("RPC response {} has no waiting request", msgId);
                return;
            }
            future.putResponse(response);
        } catch (RuntimeException e) {
            ResFuture future = ResFuture.getFuture(msg1.getMsgId());
            if (future != null) {
                future.fail(e);
            }
        }

    }

    /**
     * 发生异常
     *
     * @param ctx
     * @param cause
     * @throws Exception
     */
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        log.error("client appear exception", cause);
        if (cause instanceof DecodeRpcException) {
            log.error("decode error , so close channel!");
            ctx.channel().close();
        }
    }
}