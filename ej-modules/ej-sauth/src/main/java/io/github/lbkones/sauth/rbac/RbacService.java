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
package io.github.lbkones.sauth.rbac;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.SqlItem;
import io.github.lbkones.dbaccess.orm.SqlWrapper;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.rbac.RbacTables.Tenant;
import io.github.lbkones.sauth.rbac.RbacTables.UserRole;
import io.github.lbkones.sauth.rbac.RbacTables.RolePermission;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.sauth.rbac.RbacTables.Member;
import io.github.lbkones.sauth.rbac.RbacTables.Permission;
import io.github.lbkones.sauth.rbac.RbacTables.Role;
import io.github.lbkones.pure.text.StrUtil;
import lombok.RequiredArgsConstructor;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import io.github.lbkones.sauth.rbac.RbacTables.Organization;
import io.github.lbkones.sauth.rbac.RbacTables.Department;

/**
 * 从启用的租户成员关系解析用户权限。每次请求按会话租户重新计算，撤销授权对后续请求立即生效。
 * 所有查询使用应用 ORM 的参数绑定，实例只持有线程安全的数据库入口。
 */
@RequiredArgsConstructor
public class RbacService {
    private final IDBAccess orm;

    /**
     * 解析登录时允许使用的租户，多租户用户必须明确选择。
     *
     * @param userId 已认证的全局用户主键
     * @param tenantId 请求的租户，可为空
     * @return 唯一匹配的有效租户
     * @throws EasyException 没有有效成员关系或租户选择不明确
     */
    public Long resolveTenant(Long userId, Long tenantId) {
        if (userId == null) {
            throw new EasyException(BusCode.A00051);
        }
        var membership = new SqlWrapper(
                SqlItem.of("tenant_id", "m", Member.class, "tenant_id", "org_code", "dept_code"),
                SqlItem.join(),
                SqlItem.of("tenant_id", "t", Tenant.class, "")
        ).where(WhereBuild.get()
                .eq("m.user_id", userId)
                .eq("m.active", 1)
                .eq("t.active", 1));
        var members = orm.queryJoin(membership, Member.class).stream()
                .filter(m -> tenantId == null || tenantId.equals(m.getTenantId()))
                .filter(m -> assignment(m) != null).toList();
        if (tenantId == null && members.size() == 1) {
            return members.get(0).getTenantId();
        }
        if (tenantId == null || members.stream().noneMatch(member -> tenantId.equals(member.getTenantId()))) {
            throw new EasyException("请选择账号所属的有效租户");
        }
        return tenantId;
    }

    /**
     * 当前账号在选定租户的组织归属，按直属部门到根节点排列。
     *
     * @param organization 所属机构，未分配时为空
     * @param departments 含直属部门在内的完整上级链
     */
    public record Assignment(Organization organization, List<Department> departments) {
    }

    /**
     * 解析组织归属。停用、缺失、跨机构引用或循环均拒绝访问，不影响同一账号在其他租户的身份。
     *
     * @param member 已按租户和账号匹配的成员
     * @return 有效组织链，非法关联返回空，未分配组织的成员可继续使用
     */
    public Assignment assignment(Member member) {
        if (StrUtil.isBlank(member.getOrgCode())) {
            return StrUtil.isBlank(member.getDeptCode()) ? new Assignment(null, List.of()) : null;
        }
        var org = orm.queryOne(WhereBuild.get().eq("tenant_id", member.getTenantId())
                .eq("org_code", member.getOrgCode()).eq("active", 1), Organization.class);
        if (org == null) return null;
        String current = member.getDeptCode();
        var seen = new LinkedHashSet<String>();
        var path = new ArrayList<Department>();
        while (StrUtil.isNotBlank(current)) {
            if (!seen.add(current)) return null;
            var dept = orm.queryOne(WhereBuild.get().eq("tenant_id", member.getTenantId())
                    .eq("org_code", member.getOrgCode()).eq("dept_code", current).eq("active", 1), Department.class);
            if (dept == null) return null;
            path.add(dept);
            current = dept.getParentCode();
        }
        return new Assignment(org, List.copyOf(path));
    }

    /**
     * 根据成员的角色与资源映射构造现有注解识别的权限集合。
     * 独立保留未分配资源的角色，使仅要求角色的接口也可以使用。
     *
     * @param userId 已认证账号的主键
     * @param tenantId 本次身份所属的非空租户
     * @return 已启用的角色、菜单、资源与接口集合
     */
    public Set<SecurityAuthority> authorities(Long userId, Long tenantId) {
        Long tenant = resolveTenant(userId, tenantId);
        /*
         * 每条关联同时匹配租户和业务编码。租户列用于连接，编码比较放在同一查询的过滤条件中。
         */
        var roleQuery = new SqlWrapper(
                SqlItem.of("tenant_id", "r", Role.class, "role_code", "display_name", "sort_order"),
                SqlItem.join(),
                SqlItem.of("tenant_id", "u", UserRole.class, "")
        ).where(WhereBuild.get()
                .sql("r.role_code = u.role_code")
                .eq("u.tenant_id", tenant)
                .eq("u.user_id", userId)
                .eq("r.active", 1)
                .asc("r.sort_order", "r.role_code"));
        var roles = orm.queryJoin(roleQuery, Role.class);
        Set<SecurityAuthority> result = new LinkedHashSet<>();
        for (Role role : roles) {
            var grant = new SecurityAuthority();
            grant.setEnabled(true);
            grant.setRoleCode(role.getRoleCode());
            grant.setRoleName(role.getDisplayName());
            grant.setOrder(role.getSortOrder());
            result.add(grant);
        }
        if (roles.isEmpty()) {
            return result;
        }
        /*
         * 资源可由多个角色授予，最终通过授权集合去重。再次约束角色状态，避免停用角色继续授予资源。
         */
        var permissionQuery = new SqlWrapper(
                SqlItem.of("tenant_id", "p", Permission.class,
                        "permission_code", "display_name", "resource_type", "parent_code", "group_code", "resource_path", "sort_order"),
                SqlItem.join(),
                SqlItem.of("tenant_id", "g", RolePermission.class, ""),
                SqlItem.join(),
                SqlItem.of("tenant_id", "r", Role.class, ""),
                SqlItem.join(),
                SqlItem.of("tenant_id", "u", UserRole.class, "")
        ).where(WhereBuild.get()
                .sql("p.permission_code = g.permission_code")
                .sql("g.role_code = r.role_code")
                .sql("r.role_code = u.role_code")
                .eq("u.tenant_id", tenant)
                .eq("u.user_id", userId)
                .eq("r.active", 1)
                .eq("p.active", 1)
                .asc("p.sort_order", "p.permission_code"));
        var permissions = orm.queryJoin(permissionQuery, Permission.class);
        for (Permission permission : permissions) {
            var grant = new SecurityAuthority();
            grant.setEnabled(true);
            grant.setAuthorityCode(permission.getPermissionCode());
            grant.setAuthorityName(permission.getDisplayName());
            grant.setOrder(permission.getSortOrder());
            grant.setGroup(permission.getGroupCode());
            grant.setPath(permission.getResourcePath());
            if (StrUtil.equals("menu", permission.getResourceType())) {
                grant.setMenuCode(permission.getPermissionCode());
                grant.setParentMenuCode(permission.getParentCode());
                grant.setMenuName(permission.getDisplayName());
                grant.setAuthorityType(1);
            } else {
                grant.setAuthorityType("api".equals(permission.getResourceType()) ? 3 : 2);
            }
            result.add(grant);
        }
        return result;
    }
}
