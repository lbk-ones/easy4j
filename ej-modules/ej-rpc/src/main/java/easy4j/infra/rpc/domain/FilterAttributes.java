package easy4j.infra.rpc.domain;

import easy4j.infra.rpc.server.RpcServer;
import easy4j.infra.rpc.client.RpcUrl;
import lombok.Data;
import lombok.experimental.Accessors;

import java.lang.reflect.Method;

/**
 * 保存单次过滤链使用的引用配置、调用方法和传输数据。
 */
@Data
@Accessors(chain = true)
public class FilterAttributes {

    /**
     * 服务名称
     */
    private String serviceName;

    /**
     * 超时时间
     */
    long timeOut;


    /**
     * 是否泛化调用
     */
    boolean isGeneralizedInvoke = false;


    /**
     * 代理对象
     */
    private Object proxy;

    /**
     * 代理方法
     */
    private Method proxyMethod;

    /**
     * 代理方法参数 传参
     */
    private Object[] proxyMethodArgs;


    /**
     * 服务端传输层数据
     */
    Transport transport;

    /**
     * 广播所有服务
     */
    boolean broadcast;
    /**
     * 异步广播所有服务
     */
    boolean broadcastAsync;

    /**
     * 直连地址
     */
    String url;

    /**
     * 启动时已经解析的引用 URL，供每次调用复用。
     */
    private RpcUrl rpcUrl;

    /**
     * 当前应用的 RPC 导出目录，用于进程内调用。
     */
    private RpcServer localServer;

    /**
     * 最大重试次数
     */
    Integer invokeRetryMaxCount;
}
