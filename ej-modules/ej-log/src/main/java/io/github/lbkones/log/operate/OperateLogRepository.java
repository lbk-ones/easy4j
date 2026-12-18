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
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.OperationLogs;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;

import java.util.List;

public interface OperateLogRepository {

    void save(OperationLogs operationLogs);

    void init();

    List<OperationLogs> queryBy(WhereBuild whereBuilder);
    PageRes page(WhereBuild whereBuilder, Page<OperationLogs> page);
}
