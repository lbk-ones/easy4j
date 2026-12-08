package easy4j.infra.rpc.exception;

/**
 * 请求可能已执行，客户端无法确认结果。
 */
public class RpcOutcomeUnknownException extends RpcException {
    public RpcOutcomeUnknownException(String message, Throwable cause) {
        super(message, cause);
    }
}
