package io.github.lbkones.sauth.login;

import io.github.lbkones.sauth.domain.SecurityUser;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;

/**
 * 仅在本次认证调用中携带附加凭据，入口由服务端设置，不接受客户端切换策略。
 * 校验后仅将重新查询的账号写入上下文。
 */
@Getter
public final class LoginAccount extends SecurityUser {
    @JsonIgnore
    private final boolean portal;
    @JsonIgnore
    private final String identifier;
    @JsonIgnore
    private final String emailCode;
    @JsonIgnore
    private final String challengeId;
    @JsonIgnore
    private final String imageCode;
    @JsonIgnore
    private final String slider;
    @JsonIgnore
    private final String newPassword;

    /**
     * 将两个协议的附加字段归一为仅供服务端读取的校验数据。
     *
     * @param portal 统一登录为真
     * @param identifier 可选标识类型，省略时查找唯一匹配
     * @param emailCode 邮箱一次性口令，与密码二选一
     * @param challengeId 图形和滑块共用的挑战编号
     * @param imageCode 图形验证码答案
     * @param slider 滑块中心位置百分比
     * @param newPassword 仅到期改密时填写
     */
    public LoginAccount(boolean portal, String identifier, String emailCode, String challengeId,
                        String imageCode, String slider, String newPassword) {
        this.portal = portal;
        this.identifier = identifier;
        this.emailCode = emailCode;
        this.challengeId = challengeId;
        this.imageCode = imageCode;
        this.slider = slider;
        this.newPassword = newPassword;
    }
}
