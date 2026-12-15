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
package easy4j.infra.dbaccess.orm.sql;

import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.enums.DbType;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.orm.OperateType;
import easy4j.infra.dbaccess.orm.RuntimeContext;

/**
 * 按产品生成清空表的语句。部分兼容数据库不支持基础方言的序列重置子句。
 */
public class TruncateSql extends AbsISql {

    /**
     * 仅处理清空整表的 ORM 请求。
     *
     * @param runtimeContext 已解析操作类型的上下文
     * @param <T> 请求绑定的实体类型
     * @return 当前请求为截断操作时返回真
     */
    @Override
    public <T> boolean match(RuntimeContext<T> runtimeContext) {
        return runtimeContext.getOperateType() == OperateType.TRUNCATE;
    }

    /**
     * 只为原生 PostgreSQL 添加 RESTART IDENTITY。openGauss 的部分部署拒绝该子句，
     * 保留普通 TRUNCATE 语义，让已有序列继续递增。SQLite 使用整表删除并保留自增序列。
     *
     * @param runtimeContext 已绑定实际产品及限定表名的上下文
     * @param <T> 当前实体类型
     * @return 本次清空表操作使用的 SQL
     */
    @Override
    public <T> String build(RuntimeContext<T> runtimeContext) {
        String dbType = runtimeContext.getDbType();
        if (DbType.SQLITE.getDb().equals(dbType)) {
            return "delete from " + runtimeContext.getDotTableName();
        }
        String sql = "truncate table " + runtimeContext.getDotTableName();
        if (StrUtil.equals(dbType, DbType.POSTGRE_SQL.getDb())) {
            sql += SP.SPACE + "restart identity";
        }
        if (StrUtil.equals(dbType, DbType.DB2.getDb())) {
            sql += SP.SPACE + "immediate";
        }
        return sql;
    }
}
