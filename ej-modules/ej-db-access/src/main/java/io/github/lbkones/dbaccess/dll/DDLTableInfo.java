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
package io.github.lbkones.dbaccess.dll;

import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

@Data
@Accessors(chain = true)
public class DDLTableInfo {

    @Desc("schema信息")
    private String schema;

    @Desc("数据库类型")
    private String dbType;

    @Desc("数据库版本")
    private String dbVersion;

    @Desc("表名")
    private String tableName;

    @Desc("数据库引擎 只支持mysql")
    private String engine;

    @Desc("字符集（支持emoji）只支持mysql")
    private String charset;

    @Desc("排序规则 只支持mysql")
    private String collate;

    @Desc("是否存在，只支持mysql 和 pg")
    private boolean ifNotExists;

    @Desc("是否临时表")
    private boolean isTemporary;

    @Desc("pg数据库，unlogged 表")
    private boolean pgUnlogged;

    @Desc("pg 继承表")
    private String pgInherits;

    @Desc("表名注释")
    private String comment;

    @Desc("内部使用，从数据库informationSchema中查出的表元信息")
    private TableMetadata tableMetadata;

    @Desc("内部使用，是否转义表名称")
    private boolean escapeTableName;

    @Desc("domain class对象")
    private Class<?> domainClass;

    @Desc("字段信息列表")
    private List<DDLFieldInfo> fieldInfoList;

    @Desc("索引信息")
    private List<DDLIndexInfo> ddlIndexInfoList;

    @Desc("配置")
    private OpConfig opConfig;

}
