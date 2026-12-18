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
package io.github.lbkones.rpc.config;


import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.epoll.Epoll;
import io.netty.channel.epoll.EpollIoHandler;
import io.netty.channel.epoll.EpollServerSocketChannel;
import io.netty.channel.epoll.EpollSocketChannel;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.ServerSocketChannel;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.util.concurrent.DefaultThreadFactory;
import io.github.lbkones.pure.concurrent.Easy4jThreads;

/**
 * 为 RPC 两端选择配套的传输通道和事件循环。只在当前平台可用时使用 epoll，
 * 客户端和服务端各自持有并关闭创建的事件循环组。
 */
public abstract class NettyBootStrap {
    /**
     * 客户端和服务端均按此读空闲时间判定连接失联，单位为秒。
     */
    protected static final int READ_IDLE_SECONDS = 45;
    /**
     * 停止事件循环时立即拒绝无关的新任务，不额外等待静默期。
     */
    protected static final int SHUTDOWN_QUIET_SECONDS = 0;
    /**
     * 网络事件循环组优雅关闭的最长等待秒数。
     */
    protected static final int SHUTDOWN_TIMEOUT_SECONDS = 5;


    public boolean isClient = false;

    /**
     * 标记当前实例管理的传输方向，此时尚未创建网络线程。
     *
     * @param isClient 客户端为 true，服务端为 false
     */
    public NettyBootStrap(boolean isClient) {
        this.isClient = isClient;
    }

    /**
     * 服务端主通道获取
     *
     * @return 返回主通道
     */
    public Class<? extends ServerSocketChannel> getMainServerChannel() {
        if (Epoll.isAvailable()) {
            return EpollServerSocketChannel.class;
        } else {
            return NioServerSocketChannel.class;
        }
    }

    /**
     * 客户端主通道
     *
     * @return 返回主通道
     */
    public Class<? extends SocketChannel> getMainClientChannel() {
        if (Epoll.isAvailable()) {
            return EpollSocketChannel.class;
        } else {
            return NioSocketChannel.class;
        }
    }

    /**
     * 检查本机是否成功加载 epoll 传输库。
     *
     * @return 本机支持 epoll 且原生库可用时为 true
     */
    public boolean isEpoll() {
        return Epoll.isAvailable();
    }

    /**
     * 为 Netty 创建独立的 I/O 事件循环。选择器与 epoll 等待固定使用 Netty 的平台线程。
     *
     * @param threadNums 事件循环线程数，为空或零时采用 Netty 默认值
     * @return 由 RPC 客户端或服务端关闭的事件循环组
     * @throws IllegalArgumentException 线程数小于零
     */
    public EventLoopGroup getEventLoop(Integer threadNums) {
        int count = threadNums == null ? 0 : threadNums;
        /*
         * Netty 4.2 将事件循环与传输实现分离。处理器工厂必须和通道类型匹配，
         * 平台线程继续使用 Netty 的 FastThreadLocalThread，避免改用虚拟线程。
         */
        boolean epoll = isEpoll();
        var threads = Easy4jThreads.platformThreadFactory(epoll ? "e4j-rpc-epoll-" : "e4j-rpc-nio-",
                new DefaultThreadFactory(MultiThreadIoEventLoopGroup.class));
        return new MultiThreadIoEventLoopGroup(count, threads,
                epoll ? EpollIoHandler.newFactory() : NioIoHandler.newFactory());
    }

}
