package easy4j.infra.rpc.exception;

/**
 * 传输层确认未开始发送请求，调用方可在剩余预算内安全重试。
 */
public class RpcNotSentException extends RpcException {
    public RpcNotSentException(String message, Throwable cause) {
        super(message, cause);
        setWillRetry(true);
    }
}
