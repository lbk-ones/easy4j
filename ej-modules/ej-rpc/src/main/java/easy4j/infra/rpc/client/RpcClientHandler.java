package easy4j.infra.rpc.client;


import easy4j.infra.rpc.codec.CallFrame;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.enums.SerializableType;
import easy4j.infra.rpc.domain.Transport;
import easy4j.infra.rpc.enums.FrameType;
import easy4j.infra.rpc.exception.DecodeRpcException;
import easy4j.infra.rpc.serializable.ISerializable;
import easy4j.infra.rpc.serializable.SerializableFactory;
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