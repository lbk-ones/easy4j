package io.github.lbkones.dbaccess.dll.op.impl.tc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;

import java.util.List;

/**
 * 保留普通单列和复合主键、唯一及检查约束，将自增主键交给列约束生成。
 * 实例仅在本次 DDL 操作中使用，连接由上下文持有。
 */
public class SQLiteOpTableConstraints extends AbstractOpTableConstraints {

    /**
     * 按当前连接的产品选择 SQLite 实现。
     *
     * @param context 已识别产品的操作上下文
     * @return 当前数据库为 SQLite 时返回真
     */
    @Override
    public boolean match(OpContext context) {
        return DbType.SQLITE.getDb().equals(context.getDbType());
    }

    /**
     * SQLite 的 AUTOINCREMENT 必须紧随列级 INTEGER PRIMARY KEY。
     * 列约束检查单列类型，此处检查整张表的主键数量并阻止重复声明。
     *
     * @param fields 当前表所有列
     * @return 有自增列时返回真
     * @throws io.github.lbkones.common.exception.EasyException 自增列属于复合主键时抛出
     */
    @Override
    protected boolean hasInlinePrimaryKey(List<DDLFieldInfo> fields) {
        boolean hasAutoIncrement = fields.stream().anyMatch(DDLFieldInfo::isAutoIncrement);
        CheckUtils.checkTrue(hasAutoIncrement && fields.stream().filter(DDLFieldInfo::isPrimary).count() != 1,
                "SQLite 复合主键不支持自增列");
        return hasAutoIncrement;
    }
}
