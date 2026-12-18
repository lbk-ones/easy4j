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
package io.github.lbkones.dbaccess.dll.op.idx;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.op.DdlTestContexts;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.impl.idx.CommonOpDdlIndexImpl;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证通用索引生成器对显式索引名和重复渲染的处理。
 */
class CommonOpDdlIndexImplTest {

    /**
     * 确认指定的索引名会出现在 SQL 中，同一索引定义再次生成时得到相同语句。
     */
    @Test
    void getIndexes() {
        CommonOpDdlIndexImpl commonOpDdlIndex = new CommonOpDdlIndexImpl();
        OpContext opContext = DdlTestContexts.forDialect(DbType.MYSQL, "MySQL");
        commonOpDdlIndex.setOpContext(opContext);
        DDLIndexInfo ddlIndexInfo = new DDLIndexInfo();
        ddlIndexInfo.setIndexTypeName("unique");
        ddlIndexInfo.setName("idx_xxxx");
        ddlIndexInfo.setKeys(new String[]{"key1","key2"});
        ddlIndexInfo.setTableName("test_table");
        String indexes = commonOpDdlIndex.getIndexes(ddlIndexInfo);
        assertTrue(indexes.contains("idx_xxxx"));
        assertEquals(indexes, commonOpDdlIndex.getIndexes(ddlIndexInfo));
    }
}
