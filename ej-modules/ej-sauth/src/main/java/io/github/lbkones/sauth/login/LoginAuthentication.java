package io.github.lbkones.sauth.login;

import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.authentication.UserNamePasswordAuthentication;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import lombok.RequiredArgsConstructor;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 接入现有认证流水线。先核验登录策略并规范化账号，再按用户名选择会话。
 * 认证结果仅保存在当前请求的上下文中，实例可安全并发复用。
 */
@RequiredArgsConstructor
public final class LoginAuthentication extends UserNamePasswordAuthentication {
    private final LoginGuard guard;

    /**
     * 会话查询要求真实账号名，因此必须先完成别名解析和凭据校验。
     *
     * @param context 本次认证
     * @return 可复用的会话，租户登录始终新建
     * @throws LoginDenied 凭据不通过或请求方法不允许
     */
    @Override
    public ISecurityEasy4jSession querySession(AuthenticationContext context) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && !"POST".equalsIgnoreCase(attributes.getRequest().getMethod())) {
            throw new LoginDenied("invalid_credentials", 401);
        }
        var user = guard.authenticate(context.getReqUser());
        context.setDbUser(user);
        var session = super.querySession(context);
        if (session != null && !LoginGuard.sessionCurrent(user, session)) {
            context.setDbSession(null);
            return null;
        }
        return session;
    }

    /**
     * 复用凭据校验取得的唯一账号，避免按别名再次查询。
     *
     * @param context 本次认证
     * @return 已验证的用户
     */
    @Override
    public ISecurityEasy4jUser queryUser(AuthenticationContext context) {
        return context.getDbUser();
    }

    /**
     * 密码与邮箱口令已经择一校验，继续应用账号状态限制。
     *
     * @param context 本次认证
     */
    @Override
    public void verifyPre(AuthenticationContext context) {
        checkUserIsNotEnable(context.getDbUser(), context);
    }

    /**
     * 按既有策略处理重复登录，不重复消费已核验的凭据。
     *
     * @param context 本次认证
     */
    @Override
    public void verify(AuthenticationContext context) {
        checkRepeatSession(context);
    }
}
