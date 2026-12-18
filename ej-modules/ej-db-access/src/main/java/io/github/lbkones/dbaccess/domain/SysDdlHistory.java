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
package io.github.lbkones.dbaccess.domain;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import lombok.Data;

import java.util.Date;

/**
 * ddl版本控制
 * select * from sys_ddl_version where ddl_name = ''
 */
@JdbcTable(name = "sys_ddl_history")
@Data
public class SysDdlHistory {

    @JdbcColumn(name = "id", isPrimaryKey = true)
    private Long id;

    /**
     * 唯一索引 UNIQUE INDEX IDX_SYS_DDL_VERSION_DDL_NAME
     */
    private String ddlName;

    /**
     * 版本
     */
    private String ddlVersion;

    /**
     * 备注
     */
    private String ddlRemark;

    /**
     * 是否成功
     */
    private Integer success;

    /**
     * 耗时
     */
    private Integer processTime;

    /**
     * 执行时间
     */
    private Date exeDate;

    /**
     * 上一次执行时间
     */
    private Date lastExeDate;


}
