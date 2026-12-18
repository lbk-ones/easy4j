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
package io.github.lbkones.dbaccess.dll.op;

import io.github.lbkones.dbaccess.dialect.DatabaseVariants;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.op.api.OpSqlCommands;
import io.github.lbkones.dbaccess.dll.op.impl.mp.JavaClassMetaInfoParse;
import io.github.lbkones.dbaccess.dll.op.impl.sc.AbstractOpSqlCommands;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.PrimaryKeyMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import lombok.Data;
import lombok.experimental.Accessors;

import javax.sql.DataSource;

import java.sql.Connection;
import java.util.List;
import java.util.Map;

/**
 * OpContext
 * op的上下文
 *
 * @author bokun.li
 * @date 2025/8/23
 */
@Data
@Accessors(chain = true)
public class OpContext  extends RuntimeContext<Object> {

    /**
     * 当前连接识别出的实际数据库标识，供专用 DDL 规则选择。
     */
    private String dbType;

    /**
     * 获取当前产品复用的基础 SQL 方言，不改变表模型和上下文的产品标识。
     *
     * @return 基础数据库标识，未指定类型时为空
     */
    public String getBaseDbType() {
        return DatabaseVariants.baseType(dbType);
    }

    // 数据库版本
    private String dbVersion;

    // mysql拿catalog当schema 其他数据库不一定是这个
    private String connectionCatalog;

    // 这个不一定有值 看驱动实现
    private String connectionSchema;

    // 数据库中已有的列信息
    private List<DatabaseColumnMetadata> dbColumns;
    // 表信息
    /**
     * @see AbstractOpSqlCommands#dynamicSave(Map)
     */
    private TableMetadata tableMetadata;
    // 主键信息
    private List<PrimaryKeyMetadata> primaryKes;

    // 传入的schema信息
    private String schema;

    // 表名称
    private String tableName;

    // 传入的数据源信息
    private DataSource dataSource;

    // 获取的全局连接
    private Connection connection;

    private Dialect dialect;

    private AccessUtils accessUtils;

    /**
     * 解析出来的表元数据
     * 单表操作这个值不会变化
     * 如果是多表操作这个值会切换 ↓
     *
     * @see OpSqlCommands#copyDataSourceDDL(String[], String[], CopyDbConfig)
     */
    private DDLTableInfo ddlTableInfo;

    // parse java 才有这个字段
    /**
     * @see JavaClassMetaInfoParse#getDdlTableInfo()
     */
    private Class<?> domainClass;

    // 全局配置
    private OpConfig opConfig;


}
