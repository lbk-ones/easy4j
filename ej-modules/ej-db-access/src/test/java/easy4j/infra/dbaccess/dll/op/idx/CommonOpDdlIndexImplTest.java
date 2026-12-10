package easy4j.infra.dbaccess.dll.op.idx;

import easy4j.infra.common.enums.DbType;
import easy4j.infra.dbaccess.dll.idx.DDLIndexInfo;
import easy4j.infra.dbaccess.dll.op.DdlTestContexts;
import easy4j.infra.dbaccess.dll.op.OpContext;
import easy4j.infra.dbaccess.dll.op.impl.idx.CommonOpDdlIndexImpl;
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
