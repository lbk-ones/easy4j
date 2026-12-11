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
package easy4j.infra.log.operate;

import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.Page;
import easy4j.infra.dbaccess.SqlFileEnums;
import easy4j.infra.dbaccess.domain.PageRes;
import easy4j.infra.dbaccess.domain.OperationLogs;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.dbaccess.orm.conditions.WhereBuild;

import java.util.List;

public class DbOperate implements OperateLogRepository {

    private static IDBAccess dbAccess = null;
    @Override
    public void save(OperationLogs operationLogs) {
        dbAccess.save(operationLogs,OperationLogs.class);
    }

    @Override
    public void init() {
        OrmInternal.INIT_DB_FILE_PATH.add(SqlFileEnums.DB_OPERATE_LOG);
        dbAccess = OrmInternal.getNoTransactionOrm();
    }

    @Override
    public List<OperationLogs> queryBy(WhereBuild whereBuilder) {
        return dbAccess.query(whereBuilder,OperationLogs.class);
    }

    @Override
    public PageRes page(WhereBuild whereBuilder, Page<OperationLogs> page) {
        return dbAccess.queryPage(whereBuilder,page, OperationLogs.class);

    }
}
