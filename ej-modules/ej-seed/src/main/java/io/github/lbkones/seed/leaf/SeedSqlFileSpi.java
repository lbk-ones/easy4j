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
package io.github.lbkones.seed.leaf;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.SqlFileSpi;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;

import java.util.Date;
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

    /**
     * 方言脚本缺失时提供等价的建表模型，已有脚本仍优先执行。
     *
     * @param item 框架请求的初始化项
     * @return 对应的号段表或节点表模型，其他初始化项返回空列表
     */
    @Override
    public List<Class<?>> models(SqlFileEnums item) {
        return switch (item) {
            case DB_LEAF -> List.of(LeafTable.class);
            case DB_SNOW_IP -> List.of(WorkerTable.class);
            default -> List.of();
        };
    }

    /**
     * 号段表的后备建表结构，字段长度和类型沿用现有数据库脚本。
     */
    @DDLTable(tableName = "sys_leaf_alloc", comment = "分布式主键号段")
    public static class LeafTable {
        @DDLField(name = "biz_tag", dataLength = 128, isPrimary = true, isNotNull = true, comment = "业务键")
        private String bizTag;
        @DDLField(name = "max_id", isNotNull = true, defInt = 1, comment = "当前已分配的最大 ID")
        private Long maxId;
        @DDLField(isNotNull = true, comment = "初始步长")
        private Integer step;
        @DDLField(dataLength = 256, comment = "业务键描述")
        private String description;
        @DDLField(name = "update_time", defTime = true, comment = "更新时间")
        private Date updateTime;
    }

    /**
     * 雪花节点表的后备建表结构，以 IP 地址作为唯一键。
     */
    @DDLTable(tableName = "sys_work_ip", comment = "分布式主键节点 IP 记录")
    public static class WorkerTable {
        @DDLField(dataLength = 100, isPrimary = true, isNotNull = true, comment = "节点 IP 地址")
        private String ip;
        @DDLField(comment = "工作节点编号")
        private Integer num;
    }
}
