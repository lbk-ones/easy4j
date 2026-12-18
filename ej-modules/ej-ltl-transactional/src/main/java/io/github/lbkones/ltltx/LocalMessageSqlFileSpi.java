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
package io.github.lbkones.ltltx;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.SqlFileSpi;

import java.util.List;

/**
 * 本地消息和业务写入共用主库，迁移前按模块建表开关声明方言脚本。
 * 既有表的结构检查和索引补齐仍由消息服务启动时处理。
 */
public final class LocalMessageSqlFileSpi implements SqlFileSpi {

    /**
     * 根据当前应用的本地消息配置决定是否在迁移前创建消息表。
     *
     * @return 允许自动建表时的本地消息脚本，其他情况返回空列表
     */
    @Override
    public List<SqlFileEnums> collect() {
        var settings = Easy4j.getEjSysProperties().getLtl();
        return settings.isEnable() && settings.isInitializeSchema() ? List.of(SqlFileEnums.DB_LT) : List.of();
    }
}
