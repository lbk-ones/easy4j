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
package io.github.lbkones.dbaccess.dll.op.impl.mp;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.DdlMetadata;
import io.github.lbkones.dbaccess.dll.op.api.MetaInfoParse;
import lombok.Getter;
import lombok.Setter;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 补齐调用方提供的表模型与操作上下文之间的关联，并读取目标表的实际元数据。
 *
 * @author bokun.li
 */
public class ModelMetaInfoParse implements MetaInfoParse {

    @Getter
    OpContext opContext;

    @Setter
    DDLTableInfo ddlTableInfo;

    /**
     * 创建待设置模型和上下文的解析器。
     */
    public ModelMetaInfoParse() {
    }

    /**
     * 用指定表模型和上下文创建解析器。
     *
     * @param ddlTableInfo 调用方提供的期望表模型
     * @param opContext 包含有效模式、连接和方言的操作上下文
     */
    public ModelMetaInfoParse(@NotNull DDLTableInfo ddlTableInfo, OpContext opContext) {
        this.opContext = opContext;
        this.ddlTableInfo = ddlTableInfo;
    }

    /**
     * 设置用于填充模型和读取实际表的上下文。
     *
     * @param opContext 提供数据库类型、版本和模式的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 将有效模式、表名、数据库类型和版本同步至表及相关字段、索引，并读取同一对象的 JDBC 元数据。
     *
     * @return 已补齐操作上下文信息的期望表模型
     */
    @Override
    public DDLTableInfo parse() {
        CheckUtils.notNull(ddlTableInfo, "ddlTableInfo");
        CheckUtils.checkByLambda(this.ddlTableInfo, DDLTableInfo::getTableName);
        String tableName = this.ddlTableInfo.getTableName();
        String schema = opContext.getSchema();
        this.ddlTableInfo.setDbVersion(this.opContext.getDbVersion());
        this.ddlTableInfo.setSchema(schema);
        this.ddlTableInfo.setDbType(this.opContext.getDbType());

        DdlMetadata.updateContext(opContext, DdlMetadata.read(opContext, tableName, false));

        List<DDLFieldInfo> fieldInfoList = this.ddlTableInfo.getFieldInfoList();
        if (ListTs.isNotEmpty(fieldInfoList)) {
            fieldInfoList.forEach(e -> {
                e.setTableName(tableName);
                e.setSchema(schema);
                e.setDbType(opContext.getDbType());
                e.setDbVersion(opContext.getDbVersion());
            });
        }
        if (ListTs.isNotEmpty(ddlTableInfo.getDdlIndexInfoList())) {
            ddlTableInfo.getDdlIndexInfoList().forEach(index -> index.setTableName(tableName).setSchema(schema));
        }

        return ddlTableInfo;
    }
}
