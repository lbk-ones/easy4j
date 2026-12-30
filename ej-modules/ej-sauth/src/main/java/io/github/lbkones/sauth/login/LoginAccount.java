package io.github.lbkones.sauth.login;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.sauth.domain.SecurityUser;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;

/**
 * 仅在本次认证调用中携带附加凭据，入口由服务端设置，不接受客户端切换策略。
 * 普通服务调用使用包内空构造，不附带挑战答案。校验后仅将重新查询的账号写入上下文。
 */
@Getter
@RequiredArgsConstructor
@NoArgsConstructor(access = AccessLevel.PACKAGE, force = true)
public final class LoginAccount extends SecurityUser {
    /**
     * 统一登录入口标记，由服务端设置。
     */
    @JsonIgnore
    private final boolean portal;

    /**
     * 指定登录标识，省略时在策略允许的字段中查找唯一账号。
     */
    @JsonIgnore
    private final String identifier;

    @JsonIgnore
    private final String emailCode;

    @JsonIgnore
    private final String challengeId;

    @JsonIgnore
    private final String imageCode;

    /**
     * 滑块中心位置百分比。
     */
    @JsonIgnore
    private final String slider;

    /**
     * 仅在原密码到期时提交。
     */
    @JsonIgnore
    private final String newPassword;
}
