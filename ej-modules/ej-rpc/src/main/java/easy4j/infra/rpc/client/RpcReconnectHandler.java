package easy4j.infra.rpc.client;

import easy4j.infra.rpc.utils.ChannelUtils;
import easy4j.infra.rpc.utils.Host;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

import java.util.concurrent.TimeUnit;

/**
 * 在已缓存的 Easy4j 通道意外断开后发起异步重连。
 * 按指数退避安排尝试，达到配置次数或客户端关闭时结束。
 */
public class RpcReconnectHandler extends ChannelInboundHandlerAdapter {
    private final RpcClient client;

    public RpcReconnectHandler(RpcClient client) {
        this.client = client;
    }

    @Override
    public void channelInactive(ChannelHandlerContext context) {
        Host host = context.channel().attr(RpcClient.REMOTE).get();
        if (host != null && client.removeChannel(host, context.channel()) && ChannelUtils.isNeedReconnect(context)) {
            reConnected(host);
        }
        context.fireChannelInactive();
    }

    public void reConnected(Host host) {
        reconnect(host, 0);
    }

    private void reconnect(Host host, int attempt) {
        if (client.isClosed() || attempt >= client.getRpcConfig().getClient().getReconnectMaxRetryCount()) {
            return;
        }
        long seconds = 2L << Math.min(attempt, 5);
        client.getWorkerGroup().schedule(() -> {
            if (!client.isClosed()) {
                client.connect(host).addListener(future -> {
                    if (!future.isSuccess()) {
                        reconnect(host, attempt + 1);
                    }
                });
            }
        }, seconds, TimeUnit.SECONDS);
    }
}
