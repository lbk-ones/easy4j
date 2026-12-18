/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.sauth.controller;

import io.github.lbkones.sauth.login.LoginAccount;
import io.github.lbkones.sauth.login.LoginGuard;
import io.github.lbkones.sauth.login.LoginDenied;
import java.util.Map;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.sauth.annotations.NoLogin;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import io.github.lbkones.sauth.controller.RbacController.Label;
import io.github.lbkones.sauth.controller.RbacController.AppView;
import org.springframework.web.bind.annotation.*;

import java.util.Comparator;
import java.util.List;

/**
 * 提供密码登录、当前身份和退出入口。响应明确列出可公开字段，避免序列化内部会话和账号凭据。
 */
@RestController
@RequestMapping("/sauth")
public class IdentityController {
    private final SecurityService service;
    private final RbacIdentity directory;
    private final LoginGuard guard;

    /**
     * 独立身份认证场景无需组织目录。
     *
     * @param service 本地认证服务
     */
    public IdentityController(SecurityService service) {
        this(service, null);
    }

    /**
     * 启用租户服务后，在当前身份接口附带任职和应用。
     *
     * @param service 本地认证服务
     * @param directory 内置租户服务，外部授权模式下为空
     */
    public IdentityController(SecurityService service, RbacIdentity directory) {
        this(service, directory, null);
    }

    /**
     * Spring 装配时为两个身份入口提供相同的策略和挑战存储。
     *
     * @param service 本地认证服务
     * @param directory 可选租户目录
     * @param guard 策略服务，兼容手动装配时可为空
     */
    public IdentityController(SecurityService service, RbacIdentity directory, LoginGuard guard) {
        this.guard = guard;
        this.service = service;
        this.directory = directory;
    }

    /**
     * 只接受登录必需的字段。
     *
     * @param username 账号、邮箱、身份证号或手机号
     * @param password 登录密码
     * @param tenantId 租户选择，单租户可省略
     * @param identifier 可选标识类型，默认自动识别
     * @param emailCode 邮箱一次性口令，与密码二选一
     * @param challengeId 图片挑战编号
     * @param captcha 图形验证码
     * @param slider 滑块位置百分比
     * @param newPassword 密码到期时提交的新密码
     */
    public record Login(String username, String password, Long tenantId, String identifier, String emailCode,
                        String challengeId, String captcha, String slider, String newPassword) {
        /**
         * 兼容只提交账号密码的调用方。
         *
         * @param username 登录标识
         * @param password 密码
         * @param tenantId 可选租户
         */
        public Login(String username, String password, Long tenantId) {
            this(username, password, tenantId, null, null, null, null, null, null);
        }

        /**
         * 从可信的请求上下文读取来源地址，不接受调用方自行指定登录入口。
         *
         * @param request 当前请求
         * @return 只在本次校验中使用的凭据
         */
        private LoginAccount account(HttpServletRequest request) {
            var user = new LoginAccount(false, identifier, emailCode, challengeId, captcha, slider, newPassword);
            user.setUsername(username);
            user.setPassword(password);
            user.setTenantId(tenantId);
            user.setIp(request.getRemoteAddr());
            return user;
        }

        /**
         * 防止日志通过请求对象字符串输出登录明文。
         *
         * @return 固定的脱敏提示
         */
        @Override
        public String toString() {
            return "Login[已隐藏登录凭据]";
        }
    }

    /**
     * 查询普通登录要求，只公开提交表单所需字段。
     *
     * @return 登录方式及挑战开关
     */
    @NoLogin
    @GetMapping("/login-options")
    public EasyResult<Map<String, Object>> options() {
        return EasyResult.ok(guard == null ? Map.of("identifiers", List.of("username")) : guard.options(false));
    }

    /**
     * 返回一次性图形与滑块挑战，客户端不能缓存或跨入口复用。
     *
     * @param request 当前请求
     * @param response 挑战响应
     * @return 挑战编号和图像
     */
    @NoLogin
    @GetMapping("/challenge")
    public EasyResult<Map<String, Object>> challenge(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return EasyResult.ok(guard == null ? Map.of() : guard.challenge(false, request.getRemoteAddr()));
    }

    /**
     * 申请邮箱一次性登录口令，不向客户端披露账号是否存在。
     *
     * @param input 邮箱、租户和已配置挑战
     * @param request 当前请求
     * @param response 禁止缓存的投递回执
     * @return 请求已接收
     */
    @NoLogin
    @PostMapping(value = "/email-code", consumes = "application/json")
    public EasyResult<Boolean> emailCode(@RequestBody Login input, HttpServletRequest request,
                                         HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        if (guard == null) throw new LoginDenied("email_unavailable", 400);
        guard.send(input.account(request));
        return EasyResult.ok(true);
    }

    /**
     * 返回登录界面可识别的业务错误，不暴露底层校验和邮件实现。
     *
     * @param failure 已脱敏的登录拒绝原因
     * @return 稳定错误码及提示
     */
    @ExceptionHandler(LoginDenied.class)
    public EasyResult<Void> rejected(LoginDenied failure) {
        return EasyResult.error(failure.getCode(), failure.getMessage());
    }

    /**
     * 返回业务端可使用的身份和本次登录凭据。
     *
     * @param username 账号名称
     * @param tenantId 当前租户
     * @param roles 角色编码
     * @param permissions 权限编码
     * @param token 仅登录响应返回的会话令牌
     * @param userId 用户编号
     * @param name 姓名
     * @param staffNo 当前任职工号
     * @param jobTitle 当前职务
     * @param organizations 本租户内的任职机构
     * @param departments 从直属部门到根的部门链
     * @param applications 可见应用及各自有效权限
     */
    public record Identity(String username, Long tenantId, List<String> roles, List<String> permissions,
                           String token, Long userId, String name, String staffNo, String jobTitle,
                           List<Label> organizations, List<Label> departments, List<AppView> applications) {
    }

    /**
     * 在服务端验证账号并发放会话，绑定客户端设备信息。
     *
     * @param input 登录字段
     * @param request 当前请求
     * @param response 禁止客户端缓存认证响应
     * @return 成功结果的 data 包含当前身份和本次登录令牌
     */
    @NoLogin
    @PostMapping(value = "/login", consumes = "application/json")
    public EasyResult<Identity> login(@RequestBody Login input,
                                      HttpServletRequest request,
                                      HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        var user = input.account(request);
        if (StrUtil.isNotBlank(input.emailCode()) && (guard == null || !guard.policy(false).usesMail())) {
            throw new LoginDenied("invalid_credentials", 401);
        }
        /*
         * 设备编号只用于会话展示和定位，身份仍由服务端凭据校验决定。
         */
        user.setDeviceId(StrUtil.subPre(request.getHeader("X-Device-Id"), 128));
        user.setUserAgent(StrUtil.subPre(request.getHeader("User-Agent"), 512));
        var online = service.authentication(user, null);
        return EasyResult.ok(identity(online, online.getSession().getShaToken()));
    }

    /**
     * 读取认证拦截器绑定的身份，同时支持会话和 OAuth2。
     *
     * @param request 已通过认证的请求
     * @return 成功结果的 data 包含当前身份，不回传令牌
     * @throws EasyException 请求中没有已认证身份时抛出
     */
    @GetMapping("/me")
    public EasyResult<Identity> me(HttpServletRequest request) {
        var online = (OnlineUserInfo) request.getAttribute(OnlineUserInfo.class.getName());
        if (online == null) throw new EasyException(BusCode.A00034);
        return EasyResult.ok(identity(online, null));
    }

    /**
     * 退出当前本地会话。
     *
     * @return 成功结果的 data 表示是否撤销了本地会话
     */
    @PostMapping("/logout")
    public EasyResult<Boolean> logout() {
        var online = service.logout();
        return EasyResult.ok(online != null && online.getSession() != null);
    }

    /**
     * 按允许的字段生成身份视图。
     *
     * @param online 已校验身份
     * @param token 本次登录令牌，查询时传空
     * @return 公开身份
     */
    private Identity identity(OnlineUserInfo online, String token) {
        /*
         * 优先按业务排序号输出；同序或外部授权未提供排序号时按编码稳定排列。
         */
        var context = directory == null || token != null ? null : directory.identity(online);
        var profile = context == null ? null : directory.profile(context);
        var grants = online.getAuthorityList();
        var order = Comparator.comparing(SecurityAuthority::getOrder, Comparator.nullsLast(Integer::compareTo));
        return new Identity(online.getUserName(), online.getUser().getTenantId(),
                grants.stream().filter(SecurityAuthority::isEnabled)
                        .filter(item -> StrUtil.isNotBlank(item.getRoleCode()))
                        .sorted(order.thenComparing(SecurityAuthority::getRoleCode))
                        .map(SecurityAuthority::getRoleCode).distinct().toList(),
                grants.stream().filter(SecurityAuthority::isEnabled)
                        .filter(item -> StrUtil.isNotBlank(item.getAuthorityCode()))
                        .sorted(order.thenComparing(SecurityAuthority::getAuthorityCode))
                        .map(SecurityAuthority::getAuthorityCode).distinct().toList(),
                token, online.getUser().getUserId(), online.getUserNameCn(),
                profile == null ? null : profile.staffNo(), profile == null ? null : profile.jobTitle(),
                profile == null || profile.organization() == null ? List.of() : List.of(profile.organization()),
                profile == null ? List.of() : profile.departments(),
                context == null ? List.of() : directory.visibleApps(context));
    }
}
