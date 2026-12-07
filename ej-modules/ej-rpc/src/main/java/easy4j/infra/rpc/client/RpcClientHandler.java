package easy4j.infra.rpc.client;


import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.domain.Transport;
import easy4j.infra.rpc.enums.FrameType;
import easy4j.infra.rpc.exception.DecodeRpcException;
import easy4j.infra.rpc.serializable.ISerializable;
import easy4j.infra.rpc.serializable.SerializableFactory;
import io.netty.channel.*;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;


/**
 * rpc客户端 入栈处理器
 *
 * @author bokun
 * @since 2.0.1
 */
@EqualsAndHashCode(callSuper = true)
@Data
@ChannelHandler.Sharable
@Slf4j
public class RpcClientHandler extends ChannelDuplexHandler {

    private RpcClient client;


    public RpcClientHandler(RpcClient rpcClient) {
        this.client = rpcClient;
    }


    /**
     * 客户端接受到消息
     *
     * @param ctx
     * @param msg
     * @throws Exception
     */
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        Transport msg1 = (Transport) msg;
//        if (log.isInfoEnabled()) {
//            log.info("current client channel {} receive msg: " + msg1, ctx.channel().id());
//        }
        if (msg1.getFrameType() != FrameType.RESPONSE.getFrameType()) {
            return;
        }
        byte[] body = msg1.getBody();
        if (body == null || body.length == 0) {
            return;
        }
        try {
            ISerializable iSerializable = SerializableFactory.get(client.getRpcConfig());
            RpcResponse response = iSerializable.deserializable(body, RpcResponse.class);
            long msgId = response.getMsgId();
            ResFuture future = ResFuture.getFuture(msgId);
            if (null == future) {
                log.debug("RPC response {} has no waiting request", msgId);
                return;
            }
            future.putResponse(response);
        } catch (RuntimeException e) {
            ResFuture future = ResFuture.getFuture(msg1.getMsgId());
            if (future != null) {
                future.setCause(e);
                future.setSendOk(false);
                future.putResponse(null);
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