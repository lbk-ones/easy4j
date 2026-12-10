package easy4j.infra.rpc.exception;

/**
 * 服务发现和本地筛选后没有可用节点，保留既有 RPC 异常和重试标记语义。
 */
public class RpcNoProviderException extends RpcException {
    /**
     * 创建无候选节点的调用异常。
     *
     * @param message 包含本次服务、协议和版本的诊断信息
     */
    public RpcNoProviderException(String message) {
        super(message);
        setWillRetry(true);
    }
}
