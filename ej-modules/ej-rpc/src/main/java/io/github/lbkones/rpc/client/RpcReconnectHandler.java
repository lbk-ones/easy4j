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

import io.github.lbkones.rpc.utils.ChannelUtils;
import io.github.lbkones.rpc.utils.Host;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

import java.util.concurrent.TimeUnit;

/**
 * 在已缓存的 Easy4j 通道意外断开后发起异步重连。
 * 按指数退避安排尝试，达到配置次数或客户端关闭时结束。
 */
public class RpcReconnectHandler extends ChannelInboundHandlerAdapter {
    /**
     * 首次重连等待秒数，后续每次翻倍。
     */
    private static final long INITIAL_DELAY_SECONDS = 2L;
    /**
     * 指数退避的最大位移，重试次数上限仍取自客户端配置。
     */
    private static final int MAX_BACKOFF_SHIFT = 5;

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

    /**
     * 用有上限的指数退避安排下一次连接，关闭客户端后不再调度。
     *
     * @param host 断开的远程地址
     * @param attempt 从零开始的重连次数
     */
    private void reconnect(Host host, int attempt) {
        if (client.isClosed() || attempt >= client.getRpcConfig().getClient().getReconnectMaxRetryCount()) {
            return;
        }
        long seconds = INITIAL_DELAY_SECONDS << Math.min(attempt, MAX_BACKOFF_SHIFT);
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
