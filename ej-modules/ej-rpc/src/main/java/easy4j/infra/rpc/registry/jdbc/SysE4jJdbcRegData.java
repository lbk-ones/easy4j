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
package easy4j.infra.rpc.registry.jdbc;

import easy4j.infra.dbaccess.annotations.JdbcColumn;
import easy4j.infra.dbaccess.annotations.JdbcTable;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 表名 sys_e4j_jdbc_reg_data 注册表
 */
@Data
@JdbcTable(name = "sys_e4j_jdbc_reg_data")
public class SysE4jJdbcRegData implements Serializable {

    /**
     * 主键 自增
     */
    @JdbcColumn(isPrimaryKey = true, autoIncrement = true)
    private Long id;

    /**
     * 字段名称：data_key 是否索引：是 长度：2000 注释:键值key
     */
    private String dataKey;

    /**
     * 字段名称： data_value 字段类型： 超大字符串 注释:键值value
     */
    private String dataValue;

    /**
     * 字段名称：data_type 是否索引：是 长度：1  注释：数据类型 临时节点 0，存储节点 1
     */
    private String dataType;

    /**
     * 字段名称:create_date 字段类型：时间 注释：创建时间
     */
    private Date createDate;

    /**
     * 字段名称:last_update_date 字段类型：时间 注释：更新时间
     */
    private Date lastUpdateDate;

}
