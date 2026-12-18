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
package io.github.lbkones.dbaccess.dll.op.impl.sc;

import io.github.lbkones.pure.core.Desc;
import lombok.Data;
import lombok.experimental.Accessors;

import javax.sql.DataSource;

import jakarta.validation.constraints.NotNull;

import java.sql.Connection;

@Accessors(chain = true)
@Data
public class CopyDbConfig {

    @NotNull
    private DataSource dataSource;

    private String schema;

    private Connection connection;

    // 表前缀
    private String tablePrefix;

    // 表后缀
    private String tableSuffix;

    // 是否执行
    private boolean isExe;

    // 是否表名强制转义
    private boolean escapeTableName;


}
