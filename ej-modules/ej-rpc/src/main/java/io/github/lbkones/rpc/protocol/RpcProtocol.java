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

import io.github.lbkones.rpc.client.RpcClient;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.Host;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelPipeline;

import java.util.ServiceLoader;

/**
 * 传输协议扩展接口。第三方实现通过 {@link ServiceLoader} 加载。协议名称同时用于配置、直连 URL 和节点能力上报。
 * 同一个实现会被多个连接及调用线程复用，实现应保证线程安全。
 */
public interface RpcProtocol {
    /**
     * 返回唯一协议名。该名称须可作为 URL scheme 使用。
     */
    String name();

    /**
     * 检查当前可读字节，保留缓冲区读写索引且不得持有该缓冲区。首包不完整时返回 NEED_MORE。
     */
    Match match(ByteBuf input);

    /**
     * 协议选中后向当前连接的流水线安装服务端编解码器和业务处理器。
     */
    void configureServer(ChannelPipeline pipeline, RpcServer server);

    /**
     * 同步调用目标实例。timeoutMillis 是剩余调用预算，单位为毫秒。只有明确尚未发送请求时才可抛出 RpcNotSentException 以允许重试。
     */
    RpcResponse invoke(RpcClient client, RpcRequest request, Host host, long timeoutMillis);

    /**
     * 异步发送请求。返回的 Future 表示该协议定义的异步完成状态，调用方通过监听器接收传输错误。
     */
    ChannelFuture sendAsync(RpcClient client, RpcRequest request, Host host, long timeoutMillis);

    enum Match {
        MATCH, NEED_MORE, REJECT
    }
}
