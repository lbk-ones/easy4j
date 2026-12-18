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

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import lombok.Data;
import lombok.ToString;

/**
 * 内置授权表的 ORM 和自动建表映射。每张表使用一个主键，租户内的业务唯一性由联合唯一索引保证。
 * 成员的排序属于租户关系，同一账号可在不同租户采用不同的顺序。授权关系沿用角色和资源的顺序。
 */
public final class RbacTables {
    /**
     * 实体仅通过各自的无参构造器创建。
     */
    private RbacTables() {
    }

    /**
     * 返回启动时按依赖顺序初始化的表模型。
     *
     * @return 独立的模型数组
     */
    public static Class<?>[] models() {
        return new Class<?>[]{Tenant.class, Member.class, Role.class, Permission.class,
                UserRole.class, RolePermission.class, Audit.class,
                Organization.class, Department.class, Application.class, AppLink.class,
                Dictionary.class, DictItem.class, Setting.class};
    }

    /**
     * 业务租户，停用后所有成员暂停访问。
     */
    @Data
    @DDLTable(tableName = "sys_sec_tenant", comment = "业务租户，停用后所有成员暂停访问。", indexes = {
            @DDLIndex(name = "ix_sec_tenant_sort", keys = {"sort_order", "tenant_id"})
    })
    public static class Tenant {
        @DDLField(name = "tenant_id", isPrimary = true, isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "租户显示名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(isNotNull = true, defInt = 1, comment = "租户状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 租户成员，同一全局用户在每个租户独立启停。
     */
    @Data
    @DDLTable(tableName = "sys_sec_member", comment = "租户成员，同一全局用户在每个租户独立启停。", indexes = {
            @DDLIndex(name = "ux_sec_member", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "user_id"}),
            @DDLIndex(name = "ix_sec_member_sort", keys = {"tenant_id", "sort_order", "user_id"}),
            @DDLIndex(name = "ix_sec_member_user", keys = {"user_id", "active", "tenant_id"})
    })
    public static class Member {
        @DDLField(name = "member_id", isPrimary = true, isAutoIncrement = true, comment = "成员关系记录主键")
        private Long memberId;
        @DDLField(name = "org_code", dataLength = 128, comment = "所属机构编码")
        private String orgCode;
        @DDLField(name = "dept_code", dataLength = 128, comment = "所属部门编码")
        private String deptCode;
        @DDLField(name = "job_title", dataLength = 128, comment = "租户内职务")
        private String jobTitle;
        @DDLField(name = "staff_no", dataLength = 64, comment = "租户内工号")
        private String staffNo;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "user_id", isNotNull = true, comment = "全局用户编号")
        private Long userId;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(isNotNull = true, defInt = 1, comment = "成员状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 租户角色，角色编码在租户内唯一。
     */
    @Data
    @DDLTable(tableName = "sys_sec_role", comment = "租户角色，角色编码在租户内唯一。", indexes = {
            @DDLIndex(name = "ux_sec_role", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "role_code"}),
            @DDLIndex(name = "ix_sec_role_sort", keys = {"tenant_id", "sort_order", "role_code"})
    })
    public static class Role {
        @DDLField(name = "role_id", isPrimary = true, isAutoIncrement = true, comment = "角色记录主键")
        private Long roleId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "role_code", dataLength = 128, isNotNull = true, comment = "租户内角色编码")
        private String roleCode;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "角色显示名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(isNotNull = true, defInt = 1, comment = "角色状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 菜单、按钮或接口资源，使用权限组组织同类资源。
     */
    @Data
    @DDLTable(tableName = "sys_sec_permission", comment = "菜单、按钮或接口资源，使用权限组组织同类资源。", indexes = {
            @DDLIndex(name = "ux_sec_permission", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "permission_code"}),
            @DDLIndex(name = "ix_sec_permission_sort", keys = {"tenant_id", "sort_order", "permission_code"})
    })
    public static class Permission {
        @DDLField(name = "permission_id", isPrimary = true, isAutoIncrement = true, comment = "资源记录主键")
        private Long permissionId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "permission_code", dataLength = 128, isNotNull = true, comment = "租户内权限编码")
        private String permissionCode;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "资源显示名称")
        private String displayName;
        @DDLField(name = "resource_type", dataLength = 128, isNotNull = true, def = "api",
                comment = "资源类型，menu 菜单、button 按钮、api 接口")
        private String resourceType = "api";
        @DDLField(name = "parent_code", dataLength = 128, comment = "同租户上级菜单编码，根菜单为空")
        private String parentCode;
        @DDLField(name = "group_code", dataLength = 128, comment = "权限组编码")
        private String groupCode;
        @DDLField(name = "resource_path", dataLength = 2048, comment = "菜单路由或接口访问路径")
        private String resourcePath;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(isNotNull = true, defInt = 1, comment = "资源状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 成员与角色的多对多关联。
     */
    @Data
    @DDLTable(tableName = "sys_sec_user_role", comment = "成员与角色的多对多关联。", indexes = {
            @DDLIndex(name = "ux_sec_user_role", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "user_id", "role_code"}),
            @DDLIndex(name = "ix_sec_user_role_role", keys = {"tenant_id", "role_code"})
    })
    public static class UserRole {
        @DDLField(name = "user_role_id", isPrimary = true, isAutoIncrement = true, comment = "成员角色关联记录主键")
        private Long userRoleId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "user_id", isNotNull = true, comment = "全局用户编号")
        private Long userId;
        @DDLField(name = "role_code", dataLength = 128, isNotNull = true, comment = "租户内角色编码")
        private String roleCode;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 租户角色与权限的多对多关联。
     */
    @Data
    @DDLTable(tableName = "sys_sec_role_perm", comment = "租户角色与权限的多对多关联。", indexes = {
            @DDLIndex(name = "ux_sec_role_perm", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "role_code", "permission_code"}),
            @DDLIndex(name = "ix_sec_role_perm_perm", keys = {"tenant_id", "permission_code"})
    })
    public static class RolePermission {
        @DDLField(name = "role_perm_id", isPrimary = true, isAutoIncrement = true, comment = "角色资源关联记录主键")
        private Long rolePermId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "role_code", dataLength = 128, isNotNull = true, comment = "租户内角色编码")
        private String roleCode;
        @DDLField(name = "permission_code", dataLength = 128, isNotNull = true, comment = "租户内权限编码")
        private String permissionCode;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 管理变更日志，随写操作在同一个业务事务中提交。
     */
    @Data
    @DDLTable(tableName = "sys_sec_audit", comment = "管理变更日志，随写操作在同一个业务事务中提交。",
            indexes = @DDLIndex(name = "ix_sec_audit_time", keys = {"tenant_id", "created_at", "event_id"}))
    public static class Audit {
        @DDLField(name = "event_id", isPrimary = true, dataLength = 128, isNotNull = true, comment = "管理变更事件编号")
        private String eventId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "operator_name", dataLength = 256, isNotNull = true, comment = "执行变更的控制台账号")
        private String operatorName;
        @DDLField(name = "action_name", dataLength = 128, isNotNull = true, comment = "管理操作名称")
        private String actionName;
        @DDLField(name = "target_name", dataLength = 512, isNotNull = true, comment = "被操作的账号、角色、资源或租户标识")
        private String targetName;
        @DDLField(name = "created_at", isNotNull = true, comment = "操作时间，Unix 时间戳，单位毫秒")
        private Long createdAt;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 租户内的法人机构，统一社会信用代码在全库唯一。
     */
    @Data
    @DDLTable(tableName = "sys_sec_org", comment = "租户机构", indexes = {
            @DDLIndex(name = "ux_sec_org", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "org_code"}),
            @DDLIndex(name = "ux_sec_org_credit", type = IndexType.UNIQUE, keys = "credit_code")
    })
    public static class Organization {
        @DDLField(name = "org_id", isPrimary = true, isAutoIncrement = true, comment = "机构记录主键")
        private Long orgId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "org_code", dataLength = 128, isNotNull = true, comment = "机构编码")
        private String orgCode;
        @DDLField(name = "credit_code", dataLength = 18, isNotNull = true, comment = "统一社会信用代码")
        private String creditCode;
        @DDLField(name = "short_name", dataLength = 128, comment = "机构简称")
        private String shortName;
        @DDLField(name = "org_type", dataLength = 64, comment = "机构类型")
        private String orgType;
        @DDLField(name = "legal_person", dataLength = 100, comment = "法定代表人")
        private String legalPerson;
        @DDLField(name = "contact_name", dataLength = 100, comment = "业务联系人")
        private String contactName;
        @DDLField(name = "phone", dataLength = 48, comment = "联系电话")
        private String phone;
        @DDLField(name = "email", dataLength = 254, comment = "联系邮箱")
        private String email;
        @DDLField(name = "address", dataLength = 512, comment = "注册地址")
        private String address;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "机构名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(name = "active", isNotNull = true, defInt = 1, comment = "状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 机构下的部门树，父子节点必须属于同一租户和机构。
     */
    @Data
    @DDLTable(tableName = "sys_sec_dept", comment = "租户部门", indexes = {
            @DDLIndex(name = "ux_sec_dept", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "dept_code"})
    })
    public static class Department {
        @DDLField(name = "dept_id", isPrimary = true, isAutoIncrement = true, comment = "部门记录主键")
        private Long deptId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "dept_code", dataLength = 128, isNotNull = true, comment = "部门编码")
        private String deptCode;
        @DDLField(name = "org_code", dataLength = 128, isNotNull = true, comment = "所属机构编码")
        private String orgCode;
        @DDLField(name = "parent_code", dataLength = 128, comment = "上级部门编码")
        private String parentCode;
        @DDLField(name = "leader_id", comment = "负责人账号编号")
        private Long leaderId;
        @DDLField(name = "phone", dataLength = 48, comment = "部门电话")
        private String phone;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "部门名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(name = "active", isNotNull = true, defInt = 1, comment = "状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 租户应用目录，负责人仅用于联系，不自动授予访问权限。图标只存托管文件的稳定地址。
     * 客户端密钥仅保存高熵随机值的摘要，旧应用首次轮换时补全标识。
     */
    @Data
    @DDLTable(tableName = "sys_sec_app", comment = "租户应用", indexes = {
            @DDLIndex(name = "ux_sec_app", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "app_code"}),
            @DDLIndex(name = "ux_sec_client", type = IndexType.UNIQUE, keys = "client_id")
    })
    public static class Application {
        @DDLField(name = "app_id", isPrimary = true, isAutoIncrement = true, comment = "应用记录主键")
        private Long appId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "app_code", dataLength = 128, isNotNull = true, comment = "应用编码")
        private String appCode;
        @DDLField(name = "entry_url", dataLength = 1024, comment = "应用入口地址")
        private String entryUrl;
        @DDLField(name = "icon_url", dataLength = 256, comment = "图标固定相对地址")
        private String iconUrl;
        @DDLField(name = "client_id", dataLength = 64, comment = "全局唯一的 OAuth2 客户端标识")
        private String clientId;
        @JsonIgnore
        @ToString.Exclude
        @DDLField(name = "client_secret_hash", dataLength = 64, comment = "客户端密钥的 SHA-256 摘要")
        private String clientSecretHash;
        @DDLField(name = "secret_issued_at", comment = "密钥最近签发时间，毫秒")
        private Long secretIssuedAt;
        @DDLField(name = "redirect_uri", dataLength = 1024, comment = "精确回调地址，空表示禁用授权码")
        private String redirectUri;
        @DDLField(name = "allowed_scopes", dataLength = 512, comment = "可申请范围，以空格分隔")
        private String allowedScopes;
        @DDLField(name = "description", dataLength = 512, comment = "应用简介")
        private String description;
        @DDLField(name = "owner_id", comment = "应用负责人账号编号")
        private Long ownerId;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "应用名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(name = "active", isNotNull = true, defInt = 1, comment = "状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 应用与成员、角色、部门、机构或资源的双向关联，编码仅在所属租户解析。
     */
    @Data
    @DDLTable(tableName = "sys_sec_app_link", comment = "租户应用关联", indexes = {
            @DDLIndex(name = "ux_sec_app_link", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "app_code", "target_type", "target_code"}),
            @DDLIndex(name = "ix_sec_app_target", keys = {"tenant_id", "target_type", "target_code"})
    })
    public static class AppLink {
        @DDLField(name = "app_link_id", isPrimary = true, isAutoIncrement = true, comment = "应用关联记录主键")
        private Long appLinkId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "app_code", dataLength = 128, isNotNull = true, comment = "应用关联编码")
        private String appCode;
        @DDLField(name = "target_type", dataLength = 32, isNotNull = true, comment = "关联对象类型")
        private String targetType;
        @DDLField(name = "target_code", dataLength = 128, isNotNull = true, comment = "关联对象编码或用户编号")
        private String targetCode;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 租户内具有相同用途的枚举值集合。
     */
    @Data
    @DDLTable(tableName = "sys_sec_dict", comment = "租户字典", indexes = {
            @DDLIndex(name = "ux_sec_dict", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "dict_code"})
    })
    public static class Dictionary {
        @DDLField(name = "dict_id", isPrimary = true, isAutoIncrement = true, comment = "字典记录主键")
        private Long dictId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "dict_code", dataLength = 128, isNotNull = true, comment = "字典编码")
        private String dictCode;
        @DDLField(name = "description", dataLength = 512, comment = "字典用途")
        private String description;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "字典名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(name = "active", isNotNull = true, defInt = 1, comment = "状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 字典下的可排序选项，编码在同一字典中唯一。
     */
    @Data
    @DDLTable(tableName = "sys_sec_dict_item", comment = "租户字典项", indexes = {
            @DDLIndex(name = "ux_sec_dict_item", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "dict_code", "item_code"})
    })
    public static class DictItem {
        @DDLField(name = "item_id", isPrimary = true, isAutoIncrement = true, comment = "字典项记录主键")
        private Long itemId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "item_code", dataLength = 128, isNotNull = true, comment = "字典项编码")
        private String itemCode;
        @DDLField(name = "dict_code", dataLength = 128, isNotNull = true, comment = "所属字典编码")
        private String dictCode;
        @DDLField(name = "item_value", dataLength = 1024, isNotNull = true, comment = "字典值")
        private String itemValue;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "字典项名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(name = "active", isNotNull = true, defInt = 1, comment = "状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }

    /**
     * 租户业务参数，默认仅管理员可见，不覆盖框架启动配置。
     */
    @Data
    @DDLTable(tableName = "sys_sec_setting", comment = "租户系统配置", indexes = {
            @DDLIndex(name = "ux_sec_setting", type = IndexType.UNIQUE,
                    keys = {"tenant_id", "setting_code"})
    })
    public static class Setting {
        @DDLField(name = "setting_id", isPrimary = true, isAutoIncrement = true, comment = "系统配置记录主键")
        private Long settingId;
        @DDLField(name = "tenant_id", isNotNull = true, comment = "租户编号")
        private Long tenantId;
        @DDLField(name = "setting_code", dataLength = 128, isNotNull = true, comment = "系统配置编码")
        private String settingCode;
        @DDLField(name = "config_value", dataLength = 2048, isNotNull = true, comment = "配置值")
        private String configValue;
        @DDLField(name = "value_type", dataLength = 32, isNotNull = true, comment = "配置类型")
        private String valueType;
        @DDLField(name = "published", isNotNull = true, defInt = 0, comment = "是否允许登录用户读取")
        private Integer published = 0;
        @DDLField(name = "description", dataLength = 512, comment = "用途说明")
        private String description;
        @DDLField(name = "display_name", dataLength = 256, isNotNull = true, comment = "系统配置名称")
        private String displayName;
        @DDLField(name = "sort_order", isNotNull = true, defInt = 0, comment = "排序号，数值小的优先")
        private Integer sortOrder = 0;
        @DDLField(name = "active", isNotNull = true, defInt = 1, comment = "状态，1 启用，0 停用")
        private Integer active = 1;
        @JdbcColumn(toJson = true, typeHandler = RbacJsonHandler.class)
        @DDLField(name = "extra_json", dataLength = 4096, comment = "扩展信息，JSON 对象")
        private String extraJson;
    }
}
