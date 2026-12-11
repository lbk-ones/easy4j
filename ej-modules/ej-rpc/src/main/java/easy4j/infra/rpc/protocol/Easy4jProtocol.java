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
package easy4j.infra.rpc.protocol;

import easy4j.infra.rpc.client.RpcClient;
import easy4j.infra.rpc.codec.Codec;
import easy4j.infra.rpc.codec.RpcDecoder;
import easy4j.infra.rpc.codec.RpcEncoder;
import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.server.RpcServer;
import easy4j.infra.rpc.utils.Host;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.LengthFieldBasedFrameDecoder;

/**
 * Easy4j 二进制协议。根据请求 ID 之后的魔数识别首包，随后按报文头中的长度字段拆帧。
 * 客户端复用 TCP 通道，通过请求 ID 匹配响应，空闲连接由心跳处理器维持。
 */
public class Easy4jProtocol implements RpcProtocol {
    @Override
    public String name() {
        return RpcProtocols.EASY4J;
    }

    @Override
    public Match match(ByteBuf input) {
        if (input.readableBytes() < 12) {
            return Match.NEED_MORE;
        }
        return input.getInt(input.readerIndex() + 8) == Codec.MAGIC_NUMBER ? Match.MATCH : Match.REJECT;
    }

    public static void configureCodec(ChannelPipeline pipeline) {
        pipeline.addLast(new LengthFieldBasedFrameDecoder(Codec.MAX_FRAME_LENGTH, 14, 4, 2, 0, true));
        pipeline.addLast(new RpcDecoder());
        pipeline.addLast(new RpcEncoder());
    }

    @Override
    public void configureServer(ChannelPipeline pipeline, RpcServer server) {
        configureCodec(pipeline);
        pipeline.addLast(server.getNettyHeartbeatHandler());
        pipeline.addLast(server.getRpcServerHandler());
    }

    @Override
    public RpcResponse invoke(RpcClient client, RpcRequest request, Host host, long timeoutMillis) {
        return client.invokeEasy4j(request, host, timeoutMillis);
    }

    @Override
    public ChannelFuture sendAsync(RpcClient client, RpcRequest request, Host host, long timeoutMillis) {
        return client.sendEasy4jAsync(request, host, timeoutMillis);
    }
}
