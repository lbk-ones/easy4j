package io.github.lbkones.sauthadmin;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.SqlItem;
import io.github.lbkones.dbaccess.orm.SqlWrapper;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.controller.RbacController.AppView;
import io.github.lbkones.sauth.controller.RbacIdentity;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.rbac.RbacTables.Member;
import io.github.lbkones.sauth.rbac.RbacTables.UserRole;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Data;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.stream.Stream;

/**
 * 控制台管理员的成员查询。按当前租户连接账号、成员和可选角色关系，只选择允许展示的列。
 * 不复用全局账号快照，查询条件仅在本次调用中持有。
 */
@RequiredArgsConstructor
public final class AdminUsers {
    private final IDBAccess orm;

    /**
     * 用户筛选条件。列表支持组合查询，详情只根据一个唯一标识定位成员。
     * 页码默认 1，页大小默认 20，最大 100。
     */
    @Data
    public static class Filter {
        private Long tenantId;
        private Long userId;
        private String username;
        private String staffNo;
        private String mapCode;
        private String keyword;
        private String displayName;
        private String phone;
        private String email;
        private String orgCode;
        private String deptCode;
        private String jobTitle;
        private String roleCode;
        private Integer active;
        private Integer pageNo;
        private Integer pageSize;
    }

    /**
     * 单个租户内可展示的账号和任职信息，不投影密码、盐、证件、访问凭据等字段。
     */
    @Data
    public static class User {
        private Long tenantId;
        private Long userId;
        private String username;
        private String usernameCn;
        private String mapCode;
        private String phone;
        private String email;
        private Boolean isEnabled;
        private String orgCode;
        private String deptCode;
        private String staffNo;
        private String jobTitle;
        private Integer active;
        private Integer sortOrder;
    }

    /**
     * 区分已配置角色和当前可用权限，停用成员仍可由管理员查询其已有角色。
     *
     * @param user 成员信息
     * @param roles 直接配置的角色编码
     * @param permissions 当前有效权限
     * @param applications 当前可见的应用
     */
    public record Detail(User user, List<String> roles, List<String> permissions, List<AppView> applications) {
    }

    /**
     * 按租户分页查询。关键词匹配账号、中文名、工号、手机和邮箱，其他筛选条件同时生效。
     *
     * @param filter 至少指定租户，可选组织、部门、角色、状态和账号属性
     * @return 带总数的稳定排序分页结果，未匹配时记录为空
     * @throws EasyException 条件过长、租户、状态或分页范围无效
     */
    public PageRes list(Filter filter) {
        CheckUtils.notNull(filter, "filter");
        int page = filter.pageNo == null ? 1 : filter.pageNo;
        int size = filter.pageSize == null ? 20 : filter.pageSize;
        CheckUtils.checkTrue(page < 1 || page > 1_000_000 || size < 1 || size > 100, "分页参数不合法");
        CheckUtils.checkTrue(filter.active != null && filter.active != 0 && filter.active != 1, "成员状态无效");
        CheckUtils.checkTrue(Stream.of(filter.keyword, filter.username, filter.displayName, filter.staffNo,
                        filter.mapCode, filter.orgCode, filter.deptCode, filter.jobTitle, filter.phone, filter.email,
                        filter.roleCode).anyMatch(s -> s != null && s.length() > 256), "查询条件过长");
        return orm.queryPageJoin(query(filter), new Page<>(page, size), User.class);
    }

    /**
     * 按用户编号、账号、工号或外部映射码之一读取详情。非唯一标识命中多条时要求换用用户编号。
     *
     * @param filter 租户及一个精确标识，列表筛选项不会缩小重名检查范围
     * @return 目标成员的账号、角色、有效权限与应用
     * @throws EasyException 标识缺失、重复、成员不属于本租户或查询参数错误
     */
    public Detail detail(Filter filter) {
        CheckUtils.notNull(filter, "filter");
        long keys = Stream.of(filter.username, filter.staffNo, filter.mapCode).filter(StrUtil::isNotBlank).count();
        CheckUtils.checkTrue(keys + (filter.userId == null ? 0 : 1) != 1, "请提供一个用户编号、账号、工号或映射码");
        var exact = new Filter();
        exact.tenantId = filter.tenantId;
        exact.userId = filter.userId;
        exact.username = filter.username;
        exact.staffNo = filter.staffNo;
        exact.mapCode = filter.mapCode;
        exact.pageSize = 2;
        var users = list(exact).getRecords(User.class);
        CheckUtils.checkTrue(users.isEmpty(), "当前租户中没有该成员");
        CheckUtils.checkTrue(users.size() > 1, "标识不唯一，请改用用户编号");
        var user = users.get(0);
        var roles = orm.query(WhereBuild.get().eq("tenant_id", user.tenantId).eq("user_id", user.userId)
                .asc("role_code"), UserRole.class).stream().map(UserRole::getRoleCode).toList();
        var account = orm.queryByPrimaryKey(user.userId, SecurityUser.class);
        if (Integer.valueOf(1).equals(user.active) && RbacIdentity.enabled(account)) {
            /*
             * 只对可登录账号解析实时权限。组织失效、成员被撤销或租户停用时仍可管理其角色。
             */
            var rbac = new RbacService(orm);
            var directory = new RbacIdentity(orm, rbac);
            account.setTenantId(user.tenantId);
            var online = new OnlineUserInfo(account);
            try {
                online.setAuthorityList(rbac.authorities(user.userId, user.tenantId));
                var permissions = online.getAuthorityList().stream().filter(SecurityAuthority::isEnabled)
                        .map(SecurityAuthority::getAuthorityCode).filter(StrUtil::isNotBlank).distinct().toList();
                return new Detail(user, roles, permissions, directory.applications(online));
            } catch (EasyException inactive) {
                return new Detail(user, roles, List.of(), List.of());
            }
        }
        return new Detail(user, roles, List.of(), List.of());
    }

    /**
     * 构造只包含固定字段的关联查询。可选角色关系同时限定租户和用户，避免账号跨租户串联。
     *
     * @param f 已校验的过滤条件
     * @return 带参数化条件的 ORM 查询
     * @throws EasyException 租户或用户编号不合法
     */
    private SqlWrapper query(Filter f) {
        CheckUtils.checkTrue(f.tenantId == null || f.tenantId < 1 || f.userId != null && f.userId < 1,
                "请检查租户和用户编号");
        var query = new SqlWrapper(
                SqlItem.of("user_id", "u", SecurityUser.class, "user_id", "username", "username_cn", "map_code",
                        "phone", "email", "is_enabled"),
                SqlItem.join(),
                SqlItem.of("user_id", "m", Member.class, "tenant_id", "active", "sort_order",
                        "org_code", "dept_code", "staff_no", "job_title"));
        var where = WhereBuild.get().eq("m.tenant_id", f.tenantId).eq("u.is_deleted", 0)
                .eq(f.userId != null, "u.user_id", f.userId)
                .eq(StrUtil.isNotBlank(f.username), "u.username", f.username)
                .eq(StrUtil.isNotBlank(f.mapCode), "u.map_code", f.mapCode)
                .eq(StrUtil.isNotBlank(f.staffNo), "m.staff_no", f.staffNo)
                .eq(StrUtil.isNotBlank(f.orgCode), "m.org_code", f.orgCode)
                .eq(StrUtil.isNotBlank(f.deptCode), "m.dept_code", f.deptCode)
                .eq(StrUtil.isNotBlank(f.phone), "u.phone", f.phone)
                .eq(StrUtil.isNotBlank(f.email), "u.email", f.email)
                .eq(f.active != null, "m.active", f.active)
                .like(StrUtil.isNotBlank(f.displayName), "u.username_cn", f.displayName)
                .like(StrUtil.isNotBlank(f.jobTitle), "m.job_title", f.jobTitle);
        if (StrUtil.isNotBlank(f.keyword)) {
            String like = "%" + f.keyword + "%";
            where.sql("(u.username LIKE ? OR u.username_cn LIKE ? OR m.staff_no LIKE ? OR u.phone LIKE ? OR u.email LIKE ?)",
                    like, like, like, like, like);
        }
        if (StrUtil.isNotBlank(f.roleCode)) {
            query.getSqlItemList().add(SqlItem.join());
            query.getSqlItemList().add(SqlItem.of("user_id", "r", UserRole.class, ""));
            where.eq("r.tenant_id", f.tenantId).eq("r.role_code", f.roleCode);
        }
        return query.where(where.asc("m.sort_order", "u.user_id"));
    }
}
