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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;
import lombok.Getter;

import java.util.Arrays;
import java.util.List;

/**
 * join查询构造器适用方法
 * <hr/>
 * <pre>
 * // 如果SqlItem不指定前缀那么默认 a b c d 往后推
 * new SqlWrapper(
 *     SqlItem.of(OperationLogs::getOperatorId, OperationLogs.class,
 *             FWhereBuild.get(OperationLogs.class)
 *                     .eq(OperationLogs::getAction, "323")
 *                     .inArray(OperationLogs::getId, 1L, 2L),
 *             OperationLogs::getOperatorId, OperationLogs::getOperatorName
 *     ),
 *     SqlItem.leftJoin(),
 *     SqlItem.of("id", SysLogRecord.class, "tag", "tagDesc"),
 *     SqlItem.rightJoin(),
 *     SqlItem.of("var1", "", OperationLogs.class, "var1", "var2"),
 *     SqlItem.join(),
 *     SqlItem.of("operateCode", SysLogRecord.class, "var3", "var4"),
 *     SqlItem.join("hash join"),
 *     SqlItem.of("operateCode2", SysLogRecord.class, "var5  varxx", "wq.var6  as  wqx")
 * )
 * // .where里面是最终的条件，需要注意字段的前缀要和前面写的SqlItem对应起来
 * .where(
 *      FWhereBuild.get(SysLogRecord.class)
 *      .sql(true, "a.operateId = ? and b.tag = ?", "23", "25")
 * )
 * </pre>
 *
 * @author bokun.li
 * @since 2.1.4
 */
public class SqlWrapper {

    @Getter
    private final List<SqlItem> sqlItemList = ListTs.newLinkedList();

    @Getter
    private IWhere whereBuild;

    public SqlWrapper(SqlItem... sqlItem) {
        sqlItemList.addAll(Arrays.asList(sqlItem));
    }

    public SqlWrapper where(IWhere whereBuild){
        this.whereBuild = whereBuild;
        return this;
    }

}
