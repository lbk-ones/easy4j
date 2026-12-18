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

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.sauth.controller.RbacController.*;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.rbac.RbacTables.*;
import io.github.lbkones.pure.text.StrUtil;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 统一解析当前登录成员的任职与应用范围。一次请求只解析一次组织链，
 * 只读服务不保存成员状态，供身份详情与独立查询接口共享。
 */
@RequiredArgsConstructor
public class RbacIdentity {
    private final IDBAccess orm;
    private final RbacService rbac;

    /**
     * 按登录时的状态要求重新检查内置账号。会话和授权令牌不能绕过停用、锁定和过期限制。
     *
     * @param account 当前数据库记录，已移除时可为空
     * @return 是否允许继续以该身份使用服务
     */
    public static boolean enabled(SecurityUser account) {
        return account != null && !Integer.valueOf(1).equals(account.getIsDeleted()) && account.isEnabled()
                && account.isAccountNonExpired() && account.isAccountNonLocked() && account.isCredentialsNonExpired();
    }

    /**
     * 按当前成员归属、角色和资源范围计算工作台应用，与身份接口使用同一套可见性规则。
     *
     * @param online 已按当前租户重新加载权限的用户
     * @return 已启用且向该用户开放的应用
     * @throws EasyException 成员或组织无效
     */
    public List<AppView> applications(OnlineUserInfo online) {
        return visibleApps(identity(online));
    }

    /**
     * 将已校验的任职信息转换成对外字段。
     *
     * @param identity 当前租户内的成员
     * @return 不含其他租户归属的任职视图
     */
    Profile profile(Context identity) {
        var org = identity.assignment().organization();
        var member = identity.member();
        return new Profile(member.getTenantId(), identity.online().getUserName(),
                identity.online().getUserNameCn(), member.getStaffNo(), member.getJobTitle(),
                org == null ? null : new Label(org.getOrgCode(), org.getDisplayName()),
                identity.assignment().departments().stream()
                        .map(d -> new Label(d.getDeptCode(), d.getDisplayName())).toList());
    }

    /**
     * 单次请求内的可信组织上下文。
     *
     * @param online 在线身份
     * @param member 当前租户成员
     * @param assignment 通过启停校验的机构及部门链
     */
    record Context(OnlineUserInfo online, Member member, RbacService.Assignment assignment) {
    }

    /**
     * 校验拦截器绑定的身份和组织归属，缺少上下文时禁止查询。
     *
     * @param online 认证拦截器已绑定的在线身份
     * @return 已绑定租户的上下文
     * @throws EasyException 缺少身份或组织已停用
     */
    Context identity(OnlineUserInfo online) {
        if (online == null || online.getUser() == null || online.getUser().getTenantId() == null
                || online.getUser().getUserId() == null) throw new EasyException(BusCode.A00034);
        var user = online.getUser();
        var member = orm.queryOne(WhereBuild.get().eq("tenant_id", user.getTenantId())
                .eq("user_id", user.getUserId()).eq("active", 1), Member.class);
        var assignment = member == null ? null : rbac.assignment(member);
        if (assignment == null) throw new EasyException(BusCode.A00051);
        return new Context(online, member, assignment);
    }

    /**
     * 只向成员返回应用公开信息。先按租户筛出应用关系，再区分入口可见性与应用资源范围。关联应用不会产生新的业务权限。
     *
     * @param ctx 当前请求身份
     * @return 有效的应用入口
     */
    List<AppView> visibleApps(Context ctx) {
        var member = ctx.member();
        Long tenant = member.getTenantId();
        var roles = ctx.online().getAuthorityList().stream().filter(SecurityAuthority::isEnabled)
                .map(SecurityAuthority::getRoleCode).filter(Objects::nonNull).collect(Collectors.toSet());
        var departments = ctx.assignment().departments().stream().map(Department::getDeptCode).collect(Collectors.toSet());
        var links = orm.query(WhereBuild.get().eq("tenant_id", tenant), AppLink.class);
        Set<String> visible = links.stream().filter(link -> switch (link.getTargetType()) {
            case "member" -> member.getUserId().toString().equals(link.getTargetCode());
            case "role" -> roles.contains(link.getTargetCode());
            case "organization" -> link.getTargetCode().equals(member.getOrgCode());
            case "department" -> departments.contains(link.getTargetCode());
            default -> false;
        }).map(AppLink::getAppCode).collect(Collectors.toSet());
        if (visible.isEmpty()) return List.of();
        var resources = links.stream().filter(link -> "permission".equals(link.getTargetType()))
                .collect(Collectors.groupingBy(AppLink::getAppCode,
                        Collectors.mapping(AppLink::getTargetCode, Collectors.toSet())));
        var grants = tenantPermissions(ctx);
        return orm.query(WhereBuild.get().eq("tenant_id", tenant).eq("active", 1)
                        .asc("sort_order", "app_code"), Application.class).stream()
                .filter(app -> visible.contains(app.getAppCode()))
                .map(app -> new AppView(app.getAppCode(), app.getDisplayName(), app.getEntryUrl(),
                        grants.stream().filter(code -> resources.getOrDefault(app.getAppCode(), Set.of()).contains(code))
                                .toList(), app.getIconUrl(), app.getClientId(), app.getDescription())).toList();
    }

    /**
     * 读取原有权限，可按应用进一步收窄。
     *
     * @param ctx 当前请求身份
     * @param appCode 可选应用编码
     * @return 有效的权限编码
     */
    List<String> permissions(Context ctx, String appCode) {
        if (appCode != null) {
            return visibleApps(ctx).stream().filter(app -> app.code().equals(appCode))
                    .findFirst().map(AppView::permissions).orElse(List.of());
        }
        return tenantPermissions(ctx);
    }

    /**
     * 提取本次认证计算出的租户权限，应用授权只能从该集合中取交集。
     *
     * @param ctx 已认证请求上下文
     * @return 按授权排序去重的资源编码
     */
    private List<String> tenantPermissions(Context ctx) {
        return ctx.online().getAuthorityList().stream().filter(SecurityAuthority::isEnabled)
                .map(SecurityAuthority::getAuthorityCode).filter(StrUtil::isNotBlank).distinct().toList();
    }
}
