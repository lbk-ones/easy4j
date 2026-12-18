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

import io.github.lbkones.rpc.codec.Codec;
import io.github.lbkones.rpc.server.RpcServer;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;

import java.util.List;

/**
 * 同端口协议分流器。连接建立后先累计首包字节，再按配置顺序询问协议实现。
 * 选中协议后安装编解码器并移除分流器，Netty 会将尚未消费的字节交给新的处理链。
 */
public class ProtocolDetector extends ByteToMessageDecoder {
    private final List<RpcProtocol> protocols;
    private final RpcServer server;

    public ProtocolDetector(List<RpcProtocol> protocols, RpcServer server) {
        this.protocols = protocols;
        this.server = server;
    }

    @Override
    protected void decode(ChannelHandlerContext context, ByteBuf input, List<Object> output) {
        boolean needMore = false;
        for (RpcProtocol protocol : protocols) {
            RpcProtocol.Match match = protocol.match(input);
            if (match == RpcProtocol.Match.MATCH) {
                protocol.configureServer(context.pipeline(), server);
                context.pipeline().remove(this);
                return;
            }
            needMore |= match == RpcProtocol.Match.NEED_MORE;
        }
        if (!needMore || input.readableBytes() >= Codec.MAX_BODY_LENGTH) {
            context.close();
        }
    }
}
