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
package io.github.lbkones.jpa.base;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.jpa.Comment;
import io.github.lbkones.jpa.helper.StringTrimHelper;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 为使用字符串主键的实体提供审计字段。创建、更新和删除时间保留数据库本地时间，
 * 不携带时区，启用 Spring Data 审计后由监听器填写创建和更新时间。
 *
 * @author bokun
 * @date 2023/5/4
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
@Data
@Slf4j
public class BaseEntity implements Serializable {
    @Id
//	@GeneratedValue(generator = "uuid")
//	@GenericGenerator(name = "uuid", strategy = "uuid")
//	@Column(name = "id", length = 128)
    @Comment("主键ID")
    @Schema(description = "主键ID")
    private String id;

    // 创建人
    @CreatedBy
    @Column(name = "create_by", updatable = false)
    @Comment("创建人 没有则为线程名称")
    @Schema(description = "创建人")
    private String createBy;


    @CreatedDate
    @Column(name = "create_time", updatable = false)
    @Comment("创建时间")
    @Schema(description = "创建时间")
    private LocalDateTime createTime;


    // 最后更新的人
    @LastModifiedBy
    @Column(name = "last_update_by")
    @Comment("最后更新的人")
    @Schema(description = "最后更新的人")
    private String lastUpdateBy;

    // 最后更新的时间
    @LastModifiedDate
    @Column(name = "last_update_time")
    @Comment("最后更新的时间")
    @Schema(description = "最后更新的时间")
    private LocalDateTime lastUpdateTime;

    // 删除的时间
    @Column(name = "del_time")
    @Comment("删除的时间")
    @Schema(description = "删除的时间")
    private LocalDateTime delTime;

    @Column(name = "is_enabled", nullable = false)
    @Comment("-1删除、0禁用、1可用")
    @Schema(description = "-1删除、0禁用、1可用")
    private int isEnabled = 1;    //-1表示记录删除、0表示记录禁用、1表示记录可用的


    @Column(name = "version")
    @Comment("版本号")
    @Schema(description = "版本号")
    private int version;


    protected void trim() throws EasyException {
        try {
            StringTrimHelper.trim(this);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            throw new EasyException(e.getMessage());
        }
    }

}
