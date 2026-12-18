package io.github.lbkones.sauth.login;

import io.github.lbkones.common.exception.EasyException;
import lombok.Getter;

/**
 * 两种登录入口共用的可公开拒绝原因。异常不携带用户输入、密码或邮箱。
 */
@Getter
public final class LoginDenied extends EasyException {
    private final int status;

    /**
     * 通过稳定的机器码区分重新获取挑战、改密和稍后重试。
     *
     * @param code 错误码
     * @param status OAuth2 入口使用的 HTTP 状态
     */
    public LoginDenied(String code, int status) {
        super(switch (code) {
            case "invalid_challenge" -> "验证码或滑块验证失败，请刷新后重试";
            case "password_expired" -> "密码已到期，请输入原密码并设置新密码";
            case "password_policy" -> "新密码不能与原密码相同，且须符合密码规则";
            case "too_many_attempts" -> "尝试过于频繁，请稍后重试";
            case "email_unavailable" -> "当前无法发送验证码";
            default -> "登录账号或凭据无效";
        });
        setCode(code);
        this.status = status;
    }
}
