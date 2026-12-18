package io.github.lbkones.schedule.rpc;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.rpc.client.RpcClient;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.text.StrUtil;

import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

/**
 * 维护调度专用的 ej-rpc 直连传输。注册发现归分发中心管理，传输层不再二次选址。
 * 每个容器仅在需要通信时启动一对客户端和服务端，在明细回传队列停止后释放。
 */
@Slf4j
public final class TaskRpc implements AutoCloseable {

    /*
     * 分发中心自行区分未发送与受理结果不明，底层 RPC 自动重试可能导致任务重复执行。
     */
    private static final int NO_RPC_RETRIES = 0;
    private static final String IPV4_ANY = "0.0.0.0";
    private static final String IPV6_ANY = "::";
    private static final String ACCEPT_METHOD = "accept";
    private static final String WORKER = "schedule-worker";
    private static final String CENTER = "schedule-center";
    private static final Method ACCEPT = ReflectUtil.getMethod(Endpoint.class, ACCEPT_METHOD,
            String.class, JobExecutionDetail.class);

    private final ScheduleProperties options;
    private final RpcProperties properties;
    private final String session = UUID.randomUUID().toString();
    private volatile Host address;
    private RpcServer server;
    private RpcClient client;
    private boolean closed;

    /**
     * 中心接收执行明细，工作节点接收分发事件。两者通过不同的服务名隔离。
     */
    @FunctionalInterface
    public interface Endpoint {

        /**
         * 快速受理事件，业务执行、回传及持久化均不在通信线程内等待。
         *
         * @param session 随当前工作节点注册的会话凭据
         * @param event 携带全局流水号的执行事件
         * @return 成功入队或已受理时返回真，明确拒绝时返回假
         */
        boolean accept(String session, JobExecutionDetail event);
    }

    /**
     * 保存统一配置，无远程分发时不创建监听端口和网络线程。
     *
     * @param options 调度角色、端口和超时设置
     * @param properties 应用 RPC 传输基础配置
     */
    public TaskRpc(ScheduleProperties options, RpcProperties properties) {
        this.options = options;
        this.properties = properties;
    }

    /**
     * 先导出本角色唯一允许的服务，再绑定实际端口。禁用自动重试以免结果不明时重复执行。
     *
     * @param endpoint 当前应用持有的入站事件接收器
     * @return 可供其他节点访问的地址
     * @throws IllegalStateException 端点已关闭
     */
    public synchronized Host bind(Endpoint endpoint) {
        if (closed) {
            throw new IllegalStateException("调度通信已关闭");
        }
        if (address != null) {
            return address;
        }
        E4jRpcConfig config = new E4jRpcConfig(properties);
        config.setRegisterType(RegisterType.NONE);
        config.setSerializableType(SerializableType.JACKSON);
        config.setInvokeRetryMaxCount(NO_RPC_RETRIES);
        config.getClient().setProtocol(RpcProtocols.EASY4J);
        config.getClient().setInvokeTimeOutMillis(options.getRpcTimeoutMillis());
        config.getClient().setConnectTimeOutMillis(Math.min(options.getRpcTimeoutMillis(),
                config.getClient().getConnectTimeOutMillis()));
        String name = options.getRole() == ScheduleProperties.Role.WORKER ? WORKER : CENTER;
        config.getServer().setServerName(name);
        config.getServer().setProtocols(List.of(RpcProtocols.EASY4J));
        config.getServer().setSerializations(List.of(SerializableType.JACKSON));
        config.getServer().setPort(options.getPort());
        String host = options.getHost();
        if (StrUtil.isBlank(host)) {
            host = config.getServer().getBindAddress();
            if (StrUtil.isBlank(host) || IPV4_ANY.equals(host) || IPV6_ANY.equals(host)) {
                host = NetUtil.getLocalhost().getHostAddress();
            }
        }
        server = RpcServer.isolated(config);
        try {
            server.export(name, Endpoint.class, endpoint);
            client = new RpcClient(config);
            address = new Host(host, server.bind());
            /*
             * 注册中心发布 Worker 的实际监听地址，回传地址随任务下发。
             * 连接提示只包含可复制的路由选项，不能打印会话或含凭据的注册连接串。
             */
            log.info("[Easy4j Schedule] {} 监听 {}，对端设置 easy4j.schedule.role={}，"
                            + "easy4j.schedule.register-type={}，easy4j.schedule.namespace={}，"
                            + "使用同一注册中心即可自动发现和回传，无需填写对端地址。"
                            + "同机端口冲突时只修改其中一端的 easy4j.schedule.port",
                    options.getRole(), address.getAddress(),
                    options.getRole() == ScheduleProperties.Role.WORKER
                            ? ScheduleProperties.Role.CENTER : ScheduleProperties.Role.WORKER,
                    options.getRegisterType(), options.getNamespace());
            return address;
        } catch (RuntimeException failure) {
            log.error("[Easy4j Schedule] {} 监听失败，请检查绑定地址及端口 {}，"
                    + "端口冲突时可单独设置 easy4j.schedule.port", options.getRole(), options.getPort());
            server.close();
            if (client != null) {
                client.close();
            }
            throw failure;
        }
    }

    /**
     * 取得当前进程随机生成的工作节点凭据。仅用于可信注册库和内部通信，不返回给控制台。
     *
     * @return 本次启动的会话标识
     */
    public String session() {
        return session;
    }

    /**
     * 向本次选中的节点发送一次受理请求。
     *
     * @param node 本次分发选中的节点快照
     * @param event 持有中心回调地址的开始事件
     * @return 工作节点是否受理
     */
    public boolean dispatch(RegistryNode node, JobExecutionDetail event) {
        return invoke(WORKER, new Host(node.getHost(), node.getPort()),
                node.getMetadata().get(ScheduleConstants.META_SESSION), event);
    }

    /**
     * 回传执行快照。分片终态遇到通信异常时仅重发一次同一流水的结果，
     * 中心只消费一次终态，不重新调用业务。普通任务和接收事件仍按原约定上报。
     *
     * @param event 绑定原始中心地址的执行流水
     * @throws RuntimeException 结果无法送达，由历史队列记录丢弃
     */
    public void report(JobExecutionDetail event) {
        Host host = new Host(event.getCenterAddress());
        try {
            invoke(CENTER, host, session, event);
        } catch (RuntimeException failure) {
            if (event.getShardCount() == null || event.getFinishedAt() == null
                    || Thread.currentThread().isInterrupted()) {
                throw failure;
            }
            log.debug("重传分片终态，流水={}", event.getExecutionId(), failure);
            invoke(CENTER, host, session, event);
        }
    }

    /**
     * 按固定契约使用 ej-rpc 的 Jackson 编解码和直连客户端，网络异常交给调用侧判定。
     *
     * @param service 目标服务名
     * @param host 注册或分发时确认的地址
     * @param credential 工作节点会话标识
     * @param event 当前执行快照
     * @return 对端的明确受理结果
     * @throws IllegalStateException 服务拒绝调用或返回错误协议状态
     */
    private boolean invoke(String service, Host host, String credential, JobExecutionDetail event) {
        RpcRequest request = RpcRequest.of(ACCEPT, new Object[]{credential, event}, service);
        RpcCallMetadata.apply(request, RpcCallMetadata.DEFAULT_VERSION, SerializableType.JACKSON);
        var response = client.sendRequestSync(request, host);
        if (response.getCode() != RpcResponseStatus.SUCCESS.getCode()) {
            throw new IllegalStateException("调度 RPC 调用失败 " + service + " " + response.getCode());
        }
        return Boolean.TRUE.equals(response.getResult());
    }

    /**
     * 停止接收新请求并释放当前实例独占的连接，允许重复关闭。
     */
    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            if (server != null) {
                server.close();
            }
            if (client != null) {
                client.close();
            }
        }
    }
}
