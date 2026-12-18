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
package io.github.lbkones.sauth.domain;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.swagger.v3.oas.annotations.media.Schema;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Date;

/**
 * 内置全局账号，登录策略通过独立字段保存密码变更时间、连续错误和累计错误。
 *
 * @author bokun.li
 * @date 2025-05
 */
@EqualsAndHashCode(callSuper = true)
@Data
@JdbcTable(name = "sys_sec_user")
@DDLTable(tableName = "sys_sec_user", comment = "认证账号", indexes = {
        @DDLIndex(name = "ux_sec_username", keys = "username", type = IndexType.UNIQUE),
        @DDLIndex(name = "ix_sec_mapping", keys = "map_code"),
        @DDLIndex(name = "ix_sec_phone", keys = "phone"),
        @DDLIndex(name = "ix_sec_email", keys = "email")
})
@Schema(description = "系统通用用户信息")
public class SecurityUser extends AbstractSecurityEasy4jUser {


    /**
     * userId 长号 (主键)
     */
    @JdbcColumn(isPrimaryKey = true, autoIncrement = true)
    @Schema(description = "用户主键 长号 (主键)")
    @DDLField(name = "user_id")
    private Long userId;

    /**
     * 全局唯一的登录账号，同一账号可以加入多个租户。
     */
    @Schema(description = "用户名/登录账号")
    @DDLField(dataLength = 128, isNotNull = true, comment = "全局唯一登录账号")
    private String username;


    /**
     * 出生年月日
     */
    @Schema(description = "出生年月日")
    @DDLField(name = "birth_date")
    private Date birthDate;

    /**
     * 性别 0未知 1男 2女 9未说明/其他
     */
    @Schema(description = "性别 0未知 1男 2女 9未说明/其他")
    private Integer sex;

    /**
     * 头像
     */
    @Schema(description = "头像")
    @DDLField(isLob = true)
    private String avatar;

    /**
     * 审批状态
     */
    @Schema(description = "审批状态")
    @DDLField(name = "sp_status")
    private String spStatus;


    /**
     * 用户状态
     */
    @Schema(description = "用户状态")
    private Integer status;
    

    /**
     * 联系电话号码
     */
    @Schema(description = "联系电话号码")
    private String phone;
    /**
     * 身份证号
     */
    @Schema(description = "身份证号")
    @DDLField(name = "id_card")
    private String idCard;

    /**
     * 地址
     */
    @Schema(description = "地址")
    @DDLField(dataLength = 1024)
    private String address;


    /**
     * 密码（加密之后的）
     */
    @Schema(description = "密码（加密之后的）")
    @DDLField(dataLength = 255)
    private String password;


    /**
     * 中文姓名
     */
    @Schema(description = "中文姓名")
    @DDLField(name = "username_cn")
    private String usernameCn;

    /**
     * 外国名
     */
    @Schema(description = "英文姓名")
    @DDLField(name = "username_en")
    private String usernameEn;

    /**
     * 昵称
     */
    @Schema(description = "昵称")
    @DDLField(name = "nick_name")
    private String nickName;

    /**
     * 当前部门代码
     */
    @Schema(description = "当前部门代码")
    @DDLField(name = "dept_code")
    private String deptCode;

    /**
     * 邮箱
     */
    @Schema(description = "邮箱")
    private String email;

    /**
     * 当前部门名称
     */
    @Schema(description = "当前部门名称")
    @DDLField(name = "dept_name")
    private String deptName;


    /**
     * 用户是否过期 true代表没过期
     */
    @Schema(description = "用户是否没过期 true代表没过期")
    @DDLField(name = "account_non_expired")
    private boolean accountNonExpired;

    /**
     * 用户是否被锁 true代表没被锁
     */
    @Schema(description = "用户是否没被锁 true代表没被锁")
    @DDLField(name = "account_non_locked")
    private boolean accountNonLocked;

    /**
     * 密码是否过期 true代表没过期
     */
    @Schema(description = "密码是否没过期 true代表没过期")
    @DDLField(name = "credentials_non_expired")
    private boolean credentialsNonExpired;

    /**
     * 账户是否可用 true代表可用
     */
    @Schema(description = "账户是否可用 true代表可用")
    @DDLField(name = "is_enabled")
    private boolean isEnabled;

    /**
     * 是否删除 1已删除 0未删除
     */
    @Schema(description = "是否删除 1已删除 0未删除")
    @DDLField(name = "is_deleted", isNotNull = true, defInt = 0, comment = "删除标记，0 正常，1 已删除")
    private Integer isDeleted = 0;


    /**
     * 第三方映射码
     */
    @Schema(description = "第三方映射码")
    @DDLField(name = "map_code")
    private String mapCode;

    /**
     * 加密随机数
     */
    @Schema(description = "加密随机数")
    @DDLField(name = "pwd_salt")
    private String pwdSalt;


    /**
     * 创建时间
     */
    @Schema(description = "创建时间")
    @DDLField(name = "create_time")
    private Date createTime;

    /**
     * 更新时间
     */
    @Schema(description = "更新时间")
    @DDLField(name = "last_update_time")
    private Date lastUpdateTime;


    /**
     * 最后一次登录时间
     */
    @Schema(description = "最后一次登录时间")
    @DDLField(name = "last_login_time")
    private Date lastLoginTime;


    /**
     * 密码错误次数
     */
    @Schema(description = "密码错误次数")
    @DDLField(name = "pwd_error_count", isNotNull = true, defInt = 0, comment = "密码验证失败次数")
    private Integer pwdErrorCount = 0;

    @Schema(description = "密码最近修改时间")
    @DDLField(name = "pwd_changed_at")
    private Date pwdChangedAt;

    @Schema(description = "临时锁定截止时间")
    @DDLField(name = "pwd_locked_until")
    private Date pwdLockedUntil;

    @Schema(description = "累计密码错误次数")
    @DDLField(name = "pwd_failure_total", isNotNull = true, defInt = 0)
    private Long pwdFailureTotal = 0L;


    /**
     * 创建人代码
     */
    @Schema(description = "创建人代码")
    @DDLField(name = "create_by")
    private String createBy;


    /**
     * 创建人姓名
     */
    @Schema(description = "创建人姓名")
    @DDLField(name = "create_name")
    private String createName;

    /**
     * 更新人
     */
    @Schema(description = "更新人代码")
    @DDLField(name = "update_by")
    private String updateBy;

    /**
     * 更新人姓名
     */
    @Schema(description = "更新人姓名")
    @DDLField(name = "update_name")
    private String updateName;



    public static SecurityUser of(){

        return new SecurityUser();
    }

    /**
     * 生成一个可用的用户信息
     * @return 用户信息
     */
    public static SecurityUser ofEnabled(){
        SecurityUser securityUser = of();
        securityUser.setAccountNonExpired(true);
        securityUser.setAccountNonLocked(true);
        securityUser.setCredentialsNonExpired(true);
        securityUser.setEnabled(true);
        securityUser.setIsDeleted(0);
        return securityUser;
    }


    /**
     * id 可以不传
     * @param id 用户ID
     * @param username 用户账号
     * @param nameCn 用户中文
     * @return 用户信息
     */
    public static SecurityUser of(Long id,String username,String nameCn){
        SecurityUser securityUser = ofEnabled();
        securityUser.setUserId(id);
        securityUser.setUsernameCn(nameCn);
        securityUser.setUsername(username);
        return securityUser;
    }
}
