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
package easy4j.module.sauth.admin;

import easy4j.infra.common.header.CheckUtils;
import easy4j.infra.context.Easy4jContext;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.dbaccess.orm.SqlItem;
import easy4j.infra.dbaccess.orm.SqlWrapper;
import easy4j.infra.dbaccess.orm.conditions.UpdateBuild;
import easy4j.infra.dbaccess.orm.conditions.WhereBuild;
import easy4j.module.sauth.domain.SecuritySession;
import easy4j.module.sauth.domain.SecurityUser;
import easy4j.module.sauth.encryption.IPwdEncryptionService;
import easy4j.module.sauth.encryption.PwdEncryptionService;
import easy4j.module.sauth.rbac.RbacTables.*;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.util.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 控制台管理员的跨租户管理入口。每条命令限定一个租户，关联按租户内的唯一索引校验。
 * 所有写操作与审计共用一次 JDBC 事务，服务实例不保存请求状态。
 */
@RequiredArgsConstructor
public class AccessManagement {
    private final IDBAccess orm;
    private final TransactionTemplate transactions;
    private final IPwdEncryptionService passwords;
    private final boolean databaseSessions;
    private final boolean localUsers;
    private final Easy4jContext context;

    /**
     * 为已通过控制台认证的管理员创建只读的租户成员查询入口。
     *
     * @return 仅使用本地授权库的查询服务
     * @throws EasyException 未使用内置用户表
     */
    public AdminUsers users() {
        CheckUtils.checkTrue(!localUsers, "成员查询需要内置用户表");
        return new AdminUsers(orm);
    }

    /**
     * 在没有文件服务的独立管理场景中保持原有构造方式，上传图标时需要带上下文的构造器。
     *
     * @param orm 事务内的授权数据访问器
     * @param transactions 与数据访问器使用同一主库的事务模板
     * @param passwords 账号密码处理器
     * @param databaseSessions 是否使用数据库会话
     * @param localUsers 是否使用内置账号
     */
    public AccessManagement(IDBAccess orm, TransactionTemplate transactions, IPwdEncryptionService passwords,
                            boolean databaseSessions, boolean localUsers) {
        this(orm, transactions, passwords, databaseSessions, localUsers, null);
    }

    /**
     * 管理指令，只接受固定业务操作和字段。账号密码仅在新建和重置操作中读取。
     */
    @Data
    public static class Command {
        private Long tenantId;
        private String action;
        private Long userId;
        private Long sessionId;
        private String username;
        private String displayName;
        @lombok.ToString.Exclude
        private String password;
        private String orgCode;
        private String deptCode;
        private String jobTitle;
        private String staffNo;
        private String extraJson;
        private String parentCode;
        private Long leaderId;
        private String creditCode;
        private String shortName;
        private String orgType;
        private String legalPerson;
        private String contactName;
        private String phone;
        private String email;
        private String address;
        private String entryUrl;
        private String redirectUri;
        private String allowedScopes;
        private String description;
        private Long ownerId;
        private String targetType;
        private String targetCode;
        private String dictCode;
        private String itemValue;
        private String configValue;
        private String valueType;
        private Integer published;
        private boolean createOnly;
        private List<Command> organizations;
        private String code;
        private String groupCode;
        private String resourceType;
        private String resourcePath;
        private Integer active;
        private Integer sortOrder;
        private Set<String> grants;
    }

    /**
     * 仅投影允许展示的账号和成员状态，排除密码、盐及其他个人资料。
     */
    @Data
    public static class Account {
        private Long userId;
        private String username;
        private String usernameCn;
        private String orgCode;
        private String deptCode;
        private String staffNo;
        private String jobTitle;
        private String extraJson;
        private Integer active;
        private Integer sortOrder;
    }

    /**
     * 会话列表仅展示定位会话所需的标识和设备信息。
     */
    @Data
    public static class Session {
        private Long sessionId;
        private String username;
        private Long userId;
        private String usernameCn;
        private String deviceId;
        private Date createTime;
        private Date lastUpdateTime;
        private String ip;
        private String userAgent;
        private Long expireTimeSeconds;
    }

    /**
     * 页面使用的一致租户视图，首次打开时选择排序号最小的租户，同序按租户编号升序。
     *
     * @param tenants 可管理租户
     * @param tenantId 选中租户，初次部署时可为空
     * @param members 成员列表
     * @param roles 角色定义
     * @param permissions 资源定义
     * @param userRoles 用户角色关系
     * @param rolePermissions 角色资源关系
     * @param sessions 本地有效会话
     * @param audit 最近一百条变更
     * @param directory 当前租户企业目录、应用和参数，尚无租户时为空
     * @param databaseSessions 是否使用数据库会话
     */
    public record Snapshot(List<Tenant> tenants, Long tenantId, List<Account> members,
                           List<Role> roles, List<Permission> permissions, List<UserRole> userRoles,
                           List<RolePermission> rolePermissions, List<Session> sessions, List<Audit> audit,
                           DirectoryAdmin.Directory directory, boolean databaseSessions) {
    }

    /**
     * 加入已有账号时仅展示登录名和姓名，不向账号选择器传递第三方标识或凭据。
     */
    @Data
    public static class AccountOption {
        private String username;
        private String usernameCn;
    }

    /**
     * 在管理员打开选择器时，按账号名返回未加入目标租户的可选账号。
     *
     * @param tenantId 已存在的目标租户编号
     * @return 未删除的候选账号，已停用的成员仍属于原租户，不能重复加入
     * @throws easy4j.infra.common.exception.EasyException 未使用本地账号或目标租户不存在时抛出
     */
    public List<AccountOption> joinableAccounts(Long tenantId) {
        CheckUtils.checkTrue(!localUsers || tenantId == null
                || orm.queryByPrimaryKey(tenantId, Tenant.class) == null, "请检查用户存储配置或租户编号");
        /*
         * 在左连接条件里限定当前租户。其他租户的成员和暂未加入任何租户的账号都可选。
         * 实际提交时重新校验账号，成员唯一索引负责并发加入时的冲突检查。
         */
        var options = new SqlWrapper(
                SqlItem.of("user_id", "u", SecurityUser.class, "username", "username_cn"),
                SqlItem.leftJoin(),
                SqlItem.of("user_id", "m", Member.class, WhereBuild.get().eq("tenant_id", tenantId), "")
        ).where(WhereBuild.get().eq("u.is_deleted", 0).isNull("m.user_id").asc("u.username"));
        return orm.queryJoin(options, AccountOption.class);
    }

    /**
     * 查询一个租户的数据，所有联表条件显式携带租户编号。
     *
     * @param selected 可选的租户编号
     * @return 当前管理视图
     */
    public Snapshot snapshot(Long selected) {
        CheckUtils.checkTrue(!localUsers, "管理页面需要使用内置用户表");
        var tenants = orm.query(WhereBuild.get().asc("sort_order", "tenant_id"), Tenant.class);
        if (tenants.isEmpty()) {
            return new Snapshot(tenants, null, List.of(), List.of(), List.of(), List.of(),
                    List.of(), List.of(), List.of(), null, databaseSessions);
        }
        Long tenant = selected == null ? tenants.get(0).getTenantId() : selected;
        CheckUtils.checkTrue(tenants.stream().noneMatch(t -> tenant.equals(t.getTenantId())), "租户不存在");
        /*
         * 只投影管理列表需要的账号字段，状态来自当前租户的成员关系。
         */
        var memberQuery = new SqlWrapper(
                SqlItem.of("user_id", "u", SecurityUser.class, "user_id", "username", "username_cn"),
                SqlItem.join(),
                SqlItem.of("user_id", "m", Member.class, "active", "sort_order",
                        "org_code", "dept_code", "staff_no", "job_title", "extra_json")
        ).where(WhereBuild.get().eq("m.tenant_id", tenant).asc("m.sort_order", "u.user_id"));
        var members = orm.queryJoin(memberQuery, Account.class);
        var sessions = databaseSessions ? orm.query("""
                select session_id, user_id, username, username_cn, ip, user_agent, device_id,
                       create_time, last_update_time, expire_time_seconds
                from sys_sec_session
                where tenant_id = ? and is_invalid = 0 and expire_time_seconds > ? order by session_id desc
                """, Session.class, tenant, SystemClock.now()) : List.<Session>of();
        var audit = orm.queryPage(WhereBuild.get().eq("tenant_id", tenant).desc("created_at", "event_id"),
                new Page<>(1, 100), Audit.class).getRecords(Audit.class);
        return new Snapshot(tenants, tenant, members,
                orm.query(WhereBuild.get().eq("tenant_id", tenant).asc("sort_order", "role_code"), Role.class),
                orm.query(WhereBuild.get().eq("tenant_id", tenant).asc("sort_order", "permission_code"), Permission.class),
                orm.query(WhereBuild.get().eq("tenant_id", tenant).asc("user_id", "role_code"), UserRole.class),
                orm.query(WhereBuild.get().eq("tenant_id", tenant).asc("role_code", "permission_code"), RolePermission.class),
                sessions, audit, new DirectoryAdmin(orm, tenant).snapshot(), databaseSessions);
    }

    /**
     * 执行一项管理操作并丢弃回执。需要获取新应用密钥时使用 executeWithResult。
     *
     * @param input 已绑定的管理指令
     * @param operator 经过控制台验证的操作人
     */
    public void execute(Command input, String operator) {
        executeWithResult(input, operator);
    }

    /**
     * 执行管理指令并在提交后返回结果。签发的客户端密钥只出现在本次返回值中。
     *
     * @param input 已绑定的管理指令，不能通过 JSON 设置文件地址
     * @param operator 经过控制台验证的操作人
     * @return 操作回执，创建应用或轮换密钥时包含 clientSecret
     * @throws EasyException 租户、授权对象或应用配置不合法
     */
    public Map<String, Object> executeWithResult(Command input, String operator) {
        return change(input, operator, new ApplicationIcons(context));
    }

    /**
     * 上传并替换当前租户内指定应用的图标。上传期间不占用租户写锁，落库前核对应用主键。
     *
     * @param tenantId 租户编号
     * @param code 应用编码
     * @param image 客户端上传的 PNG 或 JPEG 原始字节，最多 512 KiB
     * @param operator 经过控制台验证的操作人
     * @return 含固定相对地址 iconUrl 的回执
     * @throws IOException 图片解析或文件写入失败
     * @throws EasyException 文件、租户、应用无效，或未配置托管文件服务
     */
    public Map<String, Object> uploadIcon(Long tenantId, String code, byte[] image, String operator) throws IOException {
        CheckUtils.checkTrue(!localUsers || tenantId == null || tenantId < 1 || tenantId > 9007199254740991L
                || StrUtil.isBlank(code)
                || code.length() > 128, "请指定租户和应用");
        var app = orm.queryOne(WhereBuild.get().eq("tenant_id", tenantId).eq("app_code", code), Application.class);
        CheckUtils.checkTrue(app == null || !code.equals(app.getAppCode()), "应用不存在");
        var command = new Command();
        command.setAction("uploadIcon");
        command.setTenantId(tenantId);
        command.setCode(code);
        var icons = new ApplicationIcons(context);
        icons.upload(app, image);
        return change(command, operator, icons);
    }

    /**
     * 锁定租户，使并发的全量授权和图标替换按提交顺序执行。审计只取业务标识。
     *
     * @param input 已绑定的管理指令
     * @param operator 经过控制台验证的操作人
     * @param icons 仅当前操作可见的图标变更
     * @return 管理回执
     * @throws EasyException 指令、租户或目标不合法
     */
    private Map<String, Object> change(Command input, String operator, ApplicationIcons icons) {
        CheckUtils.notNull(input, "command");
        CheckUtils.notNull(input.getAction(), "action");
        Long tenant = input.getTenantId();
        CheckUtils.checkTrue(!localUsers || tenant == null || tenant < 1 || tenant > 9007199254740991L, "请检查租户编号与用户模式");
        var result = new HashMap<String, Object>();
        result.put("message", "操作成功");
        try {
            transactions.executeWithoutResult(status -> {
                if (!"createTenant".equals(input.action)) {
                    int locked = orm.update(new UpdateBuild().setSql(true, "active = active")
                            .eq("tenant_id", tenant), Tenant.class);
                    CheckUtils.checkTrue(locked != 1, "找不到该租户");
                }
                input.extraJson = DirectoryAdmin.json(input.extraJson);
                String target = switch (input.action) {
                    case "createTenant", "editTenant" -> saveTenant(input);
                    case "createUser", "join", "editMember", "resetPassword", "memberState", "sortMember", "removeMember", "assignRoles" ->
                            changeMember(input);
                    case "saveRole", "savePermission", "deleteRole", "deletePermission", "assignPermissions", "moveMenu" ->
                            changeResource(input);
                    case "revoke" -> {
                        CheckUtils.notNull(input.sessionId, "sessionId");
                        CheckUtils.checkTrue(!databaseSessions, "当前未启用数据库会话");
                        int deleted = orm.delete(WhereBuild.get().eq("tenant_id", tenant)
                                .eq("session_id", input.sessionId), SecuritySession.class);
                        CheckUtils.checkTrue(deleted != 1, "该会话已失效");
                        yield input.sessionId.toString();
                    }
                    default -> new DirectoryAdmin(orm, tenant).execute(input, result, icons);
                };
                var log = new Audit();
                log.setEventId(UUID.randomUUID().toString());
                log.setTenantId(tenant);
                log.setOperatorName(operator);
                log.setActionName(input.action);
                log.setTargetName(target);
                log.setExtraJson("{\"source\":\"console\",\"count\":"
                        + (input.organizations != null ? input.organizations.size()
                        : input.grants == null ? 1 : input.grants.size()) + "}");
                log.setCreatedAt(SystemClock.now());
                orm.save(log, Audit.class);
            });
        } catch (RuntimeException | Error failure) {
            icons.complete(false);
            throw failure;
        }
        icons.complete(true);
        return result;
    }

    /**
     * 保存租户名称、排序和状态。编辑时省略排序或状态会保留原值，停用时撤销本地会话。
     *
     * @param input 租户变更内容
     * @return 审计目标名称
     */
    private String saveTenant(Command input) {
        checkDefinition(input);
        if ("createTenant".equals(input.action)) {
            var tenant = new Tenant();
            tenant.setTenantId(input.tenantId);
            tenant.setActive(ObjectUtil.defaultIfNull(input.active, tenant.getActive()));
            tenant.setSortOrder(ObjectUtil.defaultIfNull(input.sortOrder, tenant.getSortOrder()));
            tenant.setDisplayName(input.displayName);
            tenant.setExtraJson(input.extraJson);
            orm.save(tenant, Tenant.class);
        } else {
            var tenant = orm.queryByPrimaryKey(input.tenantId, Tenant.class);
            tenant.setDisplayName(input.displayName);
            if (input.active != null) tenant.setActive(input.active);
            if (input.sortOrder != null) tenant.setSortOrder(input.sortOrder);
            if (input.extraJson != null) tenant.setExtraJson(input.extraJson);
            orm.update(tenant, true, WhereBuild.get().eq("tenant_id", input.tenantId), Tenant.class);
            if (Integer.valueOf(0).equals(input.active) && databaseSessions) {
                orm.delete(WhereBuild.get().eq("tenant_id", input.tenantId), SecuritySession.class);
            }
        }
        return input.displayName;
    }

    /**
     * 对账号执行新增、加入、排序、重置密码、授权或退出租户操作。排序仅影响当前租户。
     * 密码属于全局账号，重置时撤销该账号在全部租户的数据库会话。
     *
     * @param input 成员操作
     * @return 审计使用的登录名
     */
    private String changeMember(Command input) {
        Long tenant = input.tenantId;
        if ("createUser".equals(input.action) || "join".equals(input.action)) {
            CheckUtils.checkTrue(StrUtil.isBlank(input.username) || !input.username.matches("[a-zA-Z0-9_.@-]{1,100}"),
                    "请检查登录账号");
            if ("createUser".equals(input.action)) {
                CheckUtils.checkTrue(StrUtil.isBlank(input.displayName) || input.displayName.length() > 100, "请填写用户姓名");
                var user = SecurityUser.of(null, input.username, input.displayName);
                user.setCreateTime(new Date());
                encodePassword(user, input.password);
                orm.save(user, SecurityUser.class);
            }
            var user = orm.queryOne(WhereBuild.get().eq("username", input.username), SecurityUser.class);
            CheckUtils.checkTrue(user == null || Integer.valueOf(1).equals(user.getIsDeleted()), "账号不存在");
            var member = new Member();
            member.setTenantId(tenant);
            member.setUserId(user.getUserId());
            member.setSortOrder(ObjectUtil.defaultIfNull(input.sortOrder, member.getSortOrder()));
            new DirectoryAdmin(orm, tenant).placeMember(input, member);
            orm.save(member, Member.class);
            return user.getUsername();
        }
        CheckUtils.notNull(input.userId, "userId");
        var member = WhereBuild.get().eq("tenant_id", tenant).eq("user_id", input.userId);
        var existing = orm.queryOne(member, Member.class);
        CheckUtils.checkTrue(existing == null, "账号不属于当前租户");
        var user = orm.queryByPrimaryKey(input.userId, SecurityUser.class);
        switch (input.action) {
            case "editMember" -> {
                new DirectoryAdmin(orm, tenant).placeMember(input, existing);
                if (input.sortOrder != null) existing.setSortOrder(input.sortOrder);
                orm.update(existing, false, member, Member.class);
            }
            case "sortMember" -> {
                CheckUtils.notNull(input.sortOrder, "sortOrder");
                orm.update(new UpdateBuild().set(true, "sort_order", input.sortOrder)
                        .eq("tenant_id", tenant).eq("user_id", input.userId), Member.class);
            }
            case "resetPassword" -> {
                encodePassword(user, input.password);
                orm.update(new UpdateBuild().set(true, "password", user.getPassword())
                        .set(true, "pwd_salt", user.getPwdSalt()).eq("user_id", input.userId), SecurityUser.class);
                if (databaseSessions) orm.delete(WhereBuild.get().eq("user_id", input.userId), SecuritySession.class);
            }
            case "assignRoles" -> {
                CheckUtils.checkTrue(input.grants == null, "请选择角色");
                var previous = orm.query(member, UserRole.class);
                for (var old : previous) {
                    if (!input.grants.contains(old.getRoleCode())) {
                        orm.delete(WhereBuild.get().eq("tenant_id", tenant).eq("user_id", input.userId)
                                .eq("role_code", old.getRoleCode()), UserRole.class);
                    }
                }
                for (String code : input.grants) {
                    if (previous.stream().anyMatch(old -> old.getRoleCode().equals(code))) continue;
                    checkCode(code);
                    CheckUtils.checkTrue(orm.queryOne(WhereBuild.get().eq("tenant_id", tenant)
                            .eq("role_code", code), Role.class) == null, "角色不存在");
                    var relation = new UserRole();
                    relation.setTenantId(tenant);
                    relation.setUserId(input.userId);
                    relation.setRoleCode(code);
                    orm.save(relation, UserRole.class);
                }
            }
            default -> {
                boolean remove = "removeMember".equals(input.action);
                if (remove) {
                    new DirectoryAdmin(orm, tenant).unlinkMember(input.userId);
                    orm.delete(member, UserRole.class);
                    orm.delete(member, Member.class);
                } else {
                    checkState(input.active);
                    orm.update(new UpdateBuild().set(true, "active", input.active)
                            .eq("tenant_id", tenant).eq("user_id", input.userId), Member.class);
                }
                if (databaseSessions && (remove || input.active == 0)) orm.delete(member, SecuritySession.class);
            }
        }
        return user.getUsername();
    }

    /**
     * 由当前加密策略和独立随机盐生成摘要。
     *
     * @param user 接收新摘要的账号
     * @param password 需要设置的密码
     */
    private void encodePassword(SecurityUser user, String password) {
        CheckUtils.checkTrue(StrUtil.isBlank(password) || password.length() < 12 || password.length() > 128,
                "密码长度应为 12 到 128 个字符");
        user.setPwdSalt(PwdEncryptionService.newSalt());
        user.setPassword(passwords.encrypt(password, user));
    }

    /**
     * 管理租户内角色和资源。删除定义时清理引用，授权替换失败时由事务恢复原集合。
     *
     * @param input 定义或授权命令
     * @return 变更的角色或资源编码
     */
    private String changeResource(Command input) {
        checkCode(input.code);
        Long tenant = input.tenantId;
        var roleKey = WhereBuild.get().eq("tenant_id", tenant).eq("role_code", input.code);
        var permissionKey = WhereBuild.get().eq("tenant_id", tenant).eq("permission_code", input.code);
        switch (input.action) {
            case "saveRole" -> {
                checkDefinition(input);
                /*
                 * 根据租户和编码定位唯一记录，编辑时保留原主键和命令未提供的排序及启停状态。
                 */
                var role = orm.queryOne(roleKey, Role.class);
                CheckUtils.checkTrue(input.createOnly && role != null, "编码已存在");
                if (role == null) role = new Role();
                role.setTenantId(tenant);
                role.setRoleCode(input.code);
                role.setActive(ObjectUtil.defaultIfNull(input.active, role.getActive()));
                role.setSortOrder(ObjectUtil.defaultIfNull(input.sortOrder, role.getSortOrder()));
                role.setDisplayName(input.displayName);
                if (input.extraJson != null) role.setExtraJson(input.extraJson);
                if (role.getRoleId() == null) orm.save(role, Role.class);
                else orm.update(role, true, roleKey, Role.class);
            }
            case "savePermission" -> {
                checkDefinition(input);
                CheckUtils.checkTrue(input.resourceType != null && !Set.of("menu", "button", "api").contains(input.resourceType),
                        "请选择资源类型");
                CheckUtils.checkTrue(input.groupCode != null && input.groupCode.length() > 128
                        || input.resourcePath != null && input.resourcePath.length() > 2048, "资源组或路径过长");
                var permission = orm.queryOne(permissionKey, Permission.class);
                CheckUtils.checkTrue(input.createOnly && permission != null, "编码已存在");
                if (permission == null) permission = new Permission();
                permission.setTenantId(tenant);
                permission.setPermissionCode(input.code);
                permission.setDisplayName(input.displayName);
                if (input.extraJson != null) permission.setExtraJson(input.extraJson);
                permission.setGroupCode(input.groupCode);
                permission.setResourceType(ObjectUtil.defaultIfNull(input.resourceType, permission.getResourceType()));
                if ("menu".equals(permission.getResourceType())) {
                    String parent = StrUtil.blankToDefault(input.parentCode, null);
                    if (parent != null) validateParent(menus(tenant), input.code, parent);
                    permission.setParentCode(parent);
                } else {
                    CheckUtils.checkTrue(StrUtil.isNotBlank(input.parentCode), "只有菜单可以设置上级菜单");
                    requireLeaf(tenant, input.code);
                    permission.setParentCode(null);
                }
                permission.setSortOrder(ObjectUtil.defaultIfNull(input.sortOrder, permission.getSortOrder()));
                permission.setResourcePath(input.resourcePath);
                permission.setActive(ObjectUtil.defaultIfNull(input.active, permission.getActive()));
                if (permission.getPermissionId() == null) orm.save(permission, Permission.class);
                else orm.update(permission, false, permissionKey, Permission.class);
            }
            case "moveMenu" -> moveMenu(input);
            case "assignPermissions" -> {
                CheckUtils.checkTrue(input.grants == null || orm.queryOne(roleKey, Role.class) == null, "角色或权限集合无效");
                var previous = orm.query(roleKey, RolePermission.class);
                for (var old : previous) {
                    if (!input.grants.contains(old.getPermissionCode())) {
                        orm.delete(WhereBuild.get().eq("tenant_id", tenant).eq("role_code", input.code)
                                .eq("permission_code", old.getPermissionCode()), RolePermission.class);
                    }
                }
                for (String code : input.grants) {
                    if (previous.stream().anyMatch(old -> old.getPermissionCode().equals(code))) continue;
                    checkCode(code);
                    CheckUtils.checkTrue(orm.queryOne(WhereBuild.get().eq("tenant_id", tenant)
                            .eq("permission_code", code), Permission.class) == null, "资源不存在");
                    var relation = new RolePermission();
                    relation.setTenantId(tenant);
                    relation.setRoleCode(input.code);
                    relation.setPermissionCode(code);
                    orm.save(relation, RolePermission.class);
                }
            }
            case "deleteRole" -> {
                new DirectoryAdmin(orm, tenant).unlink("role", input.code);
                orm.delete(roleKey, RolePermission.class);
                orm.delete(roleKey, UserRole.class);
                orm.delete(roleKey, Role.class);
            }
            case "deletePermission" -> {
                requireLeaf(tenant, input.code);
                new DirectoryAdmin(orm, tenant).unlink("permission", input.code);
                orm.delete(permissionKey, RolePermission.class);
                orm.delete(permissionKey, Permission.class);
            }
        }
        return input.code;
    }

    /**
     * 在租户写锁内读取有序菜单，排序相同时以权限编码固定顺序。
     *
     * @param tenant 当前租户编号
     * @return 包含停用菜单的完整列表
     */
    private List<Permission> menus(Long tenant) {
        return orm.query(WhereBuild.get().eq("tenant_id", tenant).eq("resource_type", "menu")
                .asc("sort_order", "permission_code"), Permission.class);
    }

    /**
     * 删除或更改类型前禁止留下悬挂的子菜单。
     *
     * @param tenant 当前租户编号
     * @param code 被修改的资源
     */
    private void requireLeaf(Long tenant, String code) {
        CheckUtils.checkTrue(orm.count(WhereBuild.get().eq("tenant_id", tenant)
                .eq("parent_code", code), Permission.class) > 0, "请先迁移或删除下级菜单");
    }

    /**
     * 沿新父链检查每个节点，禁止跨租户、非菜单及环路。
     *
     * @param menus 当前租户全部菜单
     * @param code 当前菜单编码
     * @param parent 新上级，为空表示根节点
     */
    private void validateParent(List<Permission> menus, String code, String parent) {
        Map<String, Permission> index = new HashMap<>();
        menus.forEach(menu -> index.put(menu.getPermissionCode(), menu));
        var visited = new HashSet<String>();
        visited.add(code);
        while (parent != null) {
            CheckUtils.checkTrue(!visited.add(parent), "不能将菜单移到自己或下级菜单中");
            var next = index.get(parent);
            CheckUtils.checkTrue(next == null, "上级菜单不存在");
            parent = next.getParentCode();
        }
    }

    /**
     * 以目标同级节点为锚点移动一棵子树。只重排目标同级的顺序，子树内部顺序保持原样。
     * 操作和审计共享事务，目标已被其他管理者移走时整次回滚。
     *
     * @param input code 为移动项，parentCode 为目标上级，targetCode 为其后紧邻的菜单，空表示末尾
     */
    private void moveMenu(Command input) {
        var menus = menus(input.tenantId);
        String parent = StrUtil.blankToDefault(input.parentCode, null);
        validateParent(menus, input.code, parent);
        var siblings = new ArrayList<Permission>();
        Permission moving = null;
        int position = -1;
        for (var menu : menus) {
            if (input.code.equals(menu.getPermissionCode())) {
                moving = menu;
            } else if (Objects.equals(parent, menu.getParentCode())) {
                if (menu.getPermissionCode().equals(input.targetCode)) position = siblings.size();
                siblings.add(menu);
            }
        }
        CheckUtils.checkTrue(moving == null, "待移动的菜单不存在");
        CheckUtils.checkTrue(input.targetCode != null && position < 0, "目标位置已变化，请刷新后重试");
        siblings.add(position < 0 ? siblings.size() : position, moving);
        for (int i = 0; i < siblings.size(); i++) {
            var item = siblings.get(i);
            int order = (i + 1) * 10;
            if (Objects.equals(order, item.getSortOrder()) && Objects.equals(parent, item.getParentCode())) continue;
            item.setSortOrder(order);
            item.setParentCode(parent);
            orm.update(item, false, WhereBuild.get().eq("tenant_id", input.tenantId)
                    .eq("permission_id", item.getPermissionId()), Permission.class);
        }
    }

    /**
     * 检查角色和资源的业务编码，避免空条件参与授权写入。
     *
     * @param code 编码，最多 128 个字符
     */
    private void checkCode(String code) {
        CheckUtils.checkTrue(code == null || !code.matches("[a-zA-Z0-9_.:-]{1,128}"), "请检查编码格式");
    }

    /**
     * 检查可命名授权对象的基本字段。
     *
     * @param input 包含名称和状态的命令
     */
    private void checkDefinition(Command input) {
        CheckUtils.checkTrue(StrUtil.isBlank(input.displayName) || input.displayName.length() > 256, "请填写有效名称");
        if (input.active != null) checkState(input.active);
    }

    /**
     * 只允许明确启用或停用。
     *
     * @param active 取值零或一
     */
    private void checkState(Integer active) {
        CheckUtils.checkTrue(active == null || (active != 1 && active != 0), "请选择启停状态");
    }
}
