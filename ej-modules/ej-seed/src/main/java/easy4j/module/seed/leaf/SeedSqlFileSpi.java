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
package easy4j.module.seed.leaf;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.dbaccess.SqlFileEnums;
import easy4j.infra.dbaccess.SqlFileSpi;

import java.util.List;

/**
 * 提前声明分布式主键表，避免迁移顺序取决于存储 Bean 首次实例化的时机。
 */
public final class SeedSqlFileSpi implements SqlFileSpi {

    /**
     * 只查 Bean 是否已登记，不提前创建依赖数据库的组件。
     *
     * @return 分布式主键组件所需的主库脚本，当前应用排除该组件时返回空列表
     */
    @Override
    public List<SqlFileEnums> collect() {
        if (Easy4j.isDbAutoDdlDisabled(null)) return List.of();
        var context = Easy4j.currentApplicationContext();
        return context == null || context.containsBean("leafAllocDao")
                ? List.of(SqlFileEnums.DB_LEAF, SqlFileEnums.DB_SNOW_IP) : List.of();
    }
}
