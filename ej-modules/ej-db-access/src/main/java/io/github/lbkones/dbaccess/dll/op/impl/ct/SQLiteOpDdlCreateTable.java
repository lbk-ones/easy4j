package io.github.lbkones.dbaccess.dll.op.impl.ct;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;

/**
 * 复用通用建表模板，忽略 SQLite 无法存储的独立表注释和列注释。
 * 实例仅在本次 DDL 操作中使用，连接由上下文持有。
 */
public class SQLiteOpDdlCreateTable extends AbstractOpDdlCreateTable {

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
     * 预览和建表共用空注释，避免每次比对都产生待处理的表注释。
     *
     * @return 空字符串
     */
    @Override
    public String getTableComments() {
        return "";
    }

    /**
     * 省略列注释，避免生成 COMMENT ON COLUMN。
     *
     * @param field 当前列，内容不参与生成
     * @return 空字符串
     */
    @Override
    public String getFieldComments(DDLFieldInfo field) {
        return "";
    }
}
