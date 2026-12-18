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
package io.github.lbkones.log.operate;

import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.domain.OperationLogs;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;

import java.util.List;

/**
 * 使用内部非事务 ORM 保存和查询操作日志，独立于业务操作的事务结果。
 * 切面可能早于 Spring 容器工具完成注册，实际读写时才获取框架管理的主库 ORM。
 */
public class DbOperate implements OperateLogRepository {

    /**
     * 将切面采集的操作写入主库，关闭自动建表时使用应用预建的表。
     *
     * @param operationLogs 当前操作的日志记录
     */
    @Override
    public void save(OperationLogs operationLogs) {
        OrmInternal.getNoTransactionOrm().save(operationLogs, OperationLogs.class);
    }

    /**
     * 与 Flyway 使用相同的建表入口。全局禁用时由该入口直接返回，不提前获取数据源。
     *
     * @throws IllegalStateException 操作日志表创建失败
     */
    @Override
    public void init() {
        OrmInternal.initDb(SqlFileEnums.DB_OPERATE_LOG);
    }

    /**
     * 从操作日志表查询符合条件的操作记录。
     *
     * @param whereBuilder 操作日志筛选条件
     * @return 匹配的操作记录
     */
    @Override
    public List<OperationLogs> queryBy(WhereBuild whereBuilder) {
        return OrmInternal.getNoTransactionOrm().query(whereBuilder, OperationLogs.class);
    }

    /**
     * 按指定分页参数读取操作日志。
     *
     * @param whereBuilder 操作日志筛选条件
     * @param page 当前页和每页条数
     * @return 包含匹配记录的分页结果
     */
    @Override
    public PageRes page(WhereBuild whereBuilder, Page<OperationLogs> page) {
        return OrmInternal.getNoTransactionOrm().queryPage(whereBuilder, page, OperationLogs.class);
    }
}
