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
package io.github.lbkones.registry.jdbc;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.pure.system.SysConstant;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 映射共享注册表的一条键值数据，仅供 JDBC 存储层读写。
 * 键使用业务前缀隔离命名空间，临时记录和持久策略共用表结构。
 */
@Data
@JdbcTable(name = SysConstant.JDBC_REGISTRY_TABLE)
@DDLTable(tableName = SysConstant.JDBC_REGISTRY_TABLE, ifNotExists = true,
        indexes = @DDLIndex(name = "idx_e4j_reg_type", keys = SysE4jJdbcRegData.DATA_TYPE))
@Schema(description = "共享 JDBC 注册记录")
public class SysE4jJdbcRegData implements Serializable {

    /**
     * ORM 和建表模型使用相同的列标识，路径长度继承原注册表约定。
     */
    static final String ID = "id";
    static final String DATA_KEY = "data_key";
    static final String DATA_VALUE = "data_value";
    static final String DATA_TYPE = "data_type";
    static final String LAST_UPDATE_DATE = "last_update_date";
    private static final int KEY_LENGTH = 2000;
    private static final int TYPE_LENGTH = 1;

    /**
     * 注册值在数据库中的类型编码，旧表和新建表共用同一协议。
     */
    static final String EPHEMERAL = "0";
    static final String PERSISTENT = "1";

    /**
     * 数据库生成的主键。
     */
    @DDLField(name = ID, isPrimary = true, isAutoIncrement = true, isNotNull = true)
    @JdbcColumn(isPrimaryKey = true, autoIncrement = true)
    @Schema(description = "自增主键")
    private Long id;

    /**
     * 注册路径，完整路径在表内唯一。
     */
    @DDLField(name = DATA_KEY, dataLength = KEY_LENGTH, isUnique = true, isNotNull = true)
    @Schema(description = "完整注册路径")
    private String dataKey;

    /**
     * 由业务模块按对应协议编码后的注册值。
     */
    @DDLField(name = DATA_VALUE, isLob = true)
    @Schema(description = "注册值")
    private String dataValue;

    /**
     * 类型用于隔离关闭时清理的临时数据和持久策略。
     */
    @DDLField(name = DATA_TYPE, dataLength = TYPE_LENGTH)
    @Schema(description = "临时记录为 0，持久记录为 1")
    private String dataType;

    /**
     * 首次创建该路径的时间。
     */
    @DDLField(name = "create_date")
    @Schema(description = "创建时间")
    private Date createDate;

    /**
     * 最后一次写入的时间，清理临时记录时用于限定版本。
     */
    @DDLField(name = LAST_UPDATE_DATE)
    @Schema(description = "更新时间")
    private Date lastUpdateDate;

}
