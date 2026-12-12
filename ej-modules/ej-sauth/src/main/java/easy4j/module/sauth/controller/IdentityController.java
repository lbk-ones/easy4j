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
package easy4j.module.sauth.controller;

import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.header.EasyResult;
import easy4j.infra.common.utils.BusCode;
import easy4j.module.sauth.annotations.NoLogin;
import easy4j.module.sauth.core.SecurityService;
import easy4j.module.sauth.domain.OnlineUserInfo;
import easy4j.module.sauth.domain.SecurityAuthority;
import easy4j.module.sauth.domain.SecurityUser;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import easy4j.module.sauth.controller.RbacController.Label;
import easy4j.module.sauth.controller.RbacController.AppView;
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
        this.service = service;
        this.directory = directory;
    }

    /**
     * 只接受登录必需的字段。
     *
     * @param username 全局账号名
     * @param password 登录密码
     * @param tenantId 租户选择，单租户可省略
     */
    public record Login(String username, String password, Long tenantId) {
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
        var user = new SecurityUser();
        user.setUsername(input.username());
        user.setPassword(input.password());
        user.setTenantId(input.tenantId());
        user.setIp(request.getRemoteAddr());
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
