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
package io.github.lbkones.dbaccess.dll.op.impl.al;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.op.OpContext;

/**
 * 为 SQL Server 渲染表结构变更语句，由调用方选择预览或执行。
 */
public class SqlServerOpDdlAlter extends AbstractOpDdlAlter {

    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getDbType();
        return DbType.SQL_SERVER.getDb().equals(dbType);
    }

    /**
     * 使用 SQL Server 的加列语法，在 ADD 后直接渲染列定义。
     *
     * @return 包含目标表和完整列定义占位符的加列模板
     */
    @Override
    public String getAddColumnTemplate() {
        return "alter table [" + TABLE_NAME + "] add [" + COLUMN_CONSTRAINT + "]";
    }

    @Override
    public String getRenameColumnTemplate() {
        return "EXEC sp_rename '[" + TABLE_NAME + "].[" + COLUMN_NAME + "]', '[" + NEW_COLUMN_NAME + "]', 'COLUMN';";
    }
}
