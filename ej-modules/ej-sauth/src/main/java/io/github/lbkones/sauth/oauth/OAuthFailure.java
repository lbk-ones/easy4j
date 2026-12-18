package io.github.lbkones.sauth.oauth;

/**
 * 可对外返回的协议错误，只携带固定错误码和状态，不带请求参数、账号或密钥。
 */
final class OAuthFailure extends RuntimeException {
    private final int status;

    /**
     * 标记本次请求被拒绝的原因。
     *
     * @param status HTTP 状态码
     * @param error 固定的协议错误码
     */
    OAuthFailure(int status, String error) {
        super(error);
        this.status = status;
    }

    /**
     * 获取当前错误对应的 HTTP 状态。
     *
     * @return 需要返回的 HTTP 状态码
     */
    int status() {
        return status;
    }
}
