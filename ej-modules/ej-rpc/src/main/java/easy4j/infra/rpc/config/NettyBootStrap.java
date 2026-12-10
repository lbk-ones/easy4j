package easy4j.infra.rpc.config;


import io.netty.channel.EventLoopGroup;
import io.netty.channel.epoll.Epoll;
import io.netty.channel.epoll.EpollEventLoopGroup;
import io.netty.channel.epoll.EpollServerSocketChannel;
import io.netty.channel.epoll.EpollSocketChannel;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.ServerSocketChannel;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.util.concurrent.DefaultThreadFactory;
import io.github.lbkones.pure.Easy4jThreads;

public abstract class NettyBootStrap {

    public boolean isClient = false;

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

    public boolean isEpoll() {
        return Epoll.isAvailable();
    }

    /**
     * 为 Netty 创建独立的 I/O 事件循环。选择器与 epoll 等待固定使用 Netty 的平台线程。
     *
     * @param threadNums 事件循环线程数，为空或零时采用 Netty 默认值
     * @return 由 RPC 客户端或服务端关闭的事件循环组
     */
    public EventLoopGroup getEventLoop(Integer threadNums) {
        int count = threadNums == null ? 0 : threadNums;
        if (isEpoll()) {
            return new EpollEventLoopGroup(count, Easy4jThreads.platformThreadFactory("e4j-rpc-epoll-",
                    new DefaultThreadFactory(EpollEventLoopGroup.class)));
        }
        return new NioEventLoopGroup(count, Easy4jThreads.platformThreadFactory("e4j-rpc-nio-",
                new DefaultThreadFactory(NioEventLoopGroup.class)));
    }

}
