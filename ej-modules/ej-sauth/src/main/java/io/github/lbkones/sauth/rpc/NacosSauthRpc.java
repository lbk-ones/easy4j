package io.github.lbkones.sauth.rpc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.sca.Easy4jNacosInvokerApi;
import io.github.lbkones.context.api.sca.NacosInvokeDto;
import io.github.lbkones.sauth.authentication.AuthenticationType;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.controller.IdentityController;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.http.HttpHeaders;

import java.util.Map;

/**
 * 通过 Nacos 发现认证中心并使用内部 HTTP 接口实现远程会话契约。
 * 凭据仅提交给登录入口。身份快照由认证中心按本次令牌生成，不在业务端保存账号摘要或签发会话。
 * 每个调用单独构造请求头，传输组件的生命周期由应用上下文管理。
 */
final class NacosSauthRpc implements SauthRpc {
    private final Easy4jContext context;
    private final String apiPrefix;

    /**
     * 固定当前客户端的业务接口前缀，首次调用时再获取已注册的服务发现组件。
     * 仅登录和退出经过业务控制器，远程身份校验与续期保持内部地址。
     *
     * @param context 启用了 Nacos 服务发现的应用上下文
     */
    NacosSauthRpc(Easy4jContext context) {
        this.context = context;
        this.apiPrefix = Easy4j.getEjSysProperties().getSauth().getApiPrefix();
    }

    /**
     * 先在认证中心验证密码，再用签发的令牌读取当前授权，首次登录不需要旧会话。
     *
     * @param username 登录名
     * @param password 登录密码，仅放入请求体
     * @param tenantId 可选租户，传统 Nacos 通道不按租户分配权限
     * @param ip 客户端来源，认证端按实际连接确定地址
     * @param userAgent 可选浏览器标识
     * @param deviceId 可选设备号
     * @return 受限身份或认证端返回的失败码
     */
    @Override
    public Identity login(String username, String password, Long tenantId, String ip, String userAgent, String deviceId) {
        var headers = new HttpHeaders();
        if (StrUtil.isNotBlank(deviceId)) headers.set("X-Device-Id", deviceId);
        if (StrUtil.isNotBlank(userAgent)) headers.set(HttpHeaders.USER_AGENT, userAgent);
        var input = new IdentityController.Login(username, password, tenantId);
        var result = post(apiPrefix + "/sauth/login", headers, input, null);
        var identity = read(result);
        if (identity.getErrorCode() != null) return identity;
        return verify(identity.getToken(), false);
    }

    /**
     * 从请求头提交令牌，避免将令牌放进访问日志中的请求路径。
     *
     * @param token 业务令牌或 JWT
     * @param jwt 是否按 JWT 校验
     * @return 当前身份和有效权限，拒绝时只返回错误码
     */
    @Override
    public Identity verify(String token, boolean jwt) {
        return identity(token, jwt, null);
    }

    /**
     * 注销认证中心的当前会话，不能由调用方指定其他用户名。
     *
     * @param token 当前业务令牌
     * @return 仅在认证端确认撤销时返回真
     */
    @Override
    public boolean revoke(String token) {
        if (StrUtil.isBlank(token)) return false;
        var result = post(apiPrefix + "/sauth/logout", headers(token, false), null, null);
        return result != null && result.isSuccess() && Boolean.TRUE.equals(result.getData());
    }

    /**
     * 在认证中心的有效期和续期窗口内尝试续期。
     *
     * @param token 当前业务令牌
     * @param seconds 期望的有效期，单位为秒
     * @return 服务端到期时间戳，单位为毫秒，拒绝时为空
     */
    @Override
    public Long refresh(String token, int seconds) {
        return seconds < 1 ? null : identity(token, false, seconds).getExpiresAt();
    }

    /**
     * 校验和续期共用一个受保护的接口。只信任认证中心确认的当前会话。
     *
     * @param token 当前业务令牌或 JWT
     * @param jwt 是否使用 JWT 验证
     * @param seconds 非空时申请续期，单位为秒
     * @return 有效身份或错误码
     */
    private Identity identity(String token, boolean jwt, Integer seconds) {
        if (StrUtil.isBlank(token)) return read(null);
        return read(post("/sauth/remote/identity", headers(token, jwt), null, seconds));
    }

    /**
     * 仅发送本次明确指定的令牌，禁止将上游其他身份或租户带入认证请求。
     *
     * @param token 已提供的令牌
     * @param jwt 是否使用 JWT 验证
     * @return 本次调用独有的请求头
     * @throws EasyException 令牌包含签名凭据以外的字符，不能安全写入 Cookie
     */
    private HttpHeaders headers(String token, boolean jwt) {
        /*
         * 两端可能分别选择请求头和 Cookie。只携带同一份已选令牌，不转发原始
         * Cookie 或 Authorization。限制为摘要与紧凑 JWT 的字符集，拒绝拼接其他 Cookie。
         */
        if (!token.matches("[A-Za-z0-9._~-]+")) {
            throw new EasyException(BusCode.A00035);
        }
        var headers = new HttpHeaders();
        headers.set(SysConstant.X_ACCESS_TOKEN, token);
        headers.set(HttpHeaders.COOKIE, SysConstant.X_ACCESS_TOKEN + "=" + token);
        if (jwt) headers.set(SysConstant.AUTHORIZATION_TYPE, AuthenticationType.Jwt.name());
        return headers;
    }

    /**
     * 使用认证服务的固定分组和服务名。传输异常交给上层处理，禁止按本地凭据放行。
     *
     * @param path 固定的认证接口路径
     * @param headers 本次请求头
     * @param body 登录参数，其余请求为空
     * @param seconds 续期时长，其他调用为空
     * @return 认证端的统一响应
     */
    private EasyResult<?> post(String path, HttpHeaders headers, IdentityController.Login body, Integer seconds) {
        /*
         * 禁止默认头透传覆盖显式令牌，尤其是同一线程内退出后重新登录的场景。
         */
        var request = NacosInvokeDto.builder()
                .serverName(Config.AUTH_SERVER_NAME).group(SysConstant.NACOS_AUTH_GROUP)
                .path(path).resetHeader(true).httpHeaders(headers).isJson(true).body(body)
                .paramMap(seconds == null ? null : Map.of("seconds", seconds)).build();
        String json = context.get(Easy4jNacosInvokerApi.class).post(request);
        return JacksonUtil.toObject(json, EasyResult.class);
    }

    /**
     * 失败只保留业务码，成功后只映射契约允许的字段。
     *
     * @param result 登录或会话校验结果，缺失视为无效会话
     * @return 认证快照或失败结果
     */
    private Identity read(EasyResult<?> result) {
        if (result == null || !result.isSuccess() || result.getData() == null) {
            var failure = new Identity();
            failure.setErrorCode(result == null || result.isSuccess() || StrUtil.isBlank(result.getCode())
                    ? BusCode.A00035 : result.getCode());
            return failure;
        }
        return JacksonUtil.getMapper().convertValue(result.getData(), Identity.class);
    }
}
