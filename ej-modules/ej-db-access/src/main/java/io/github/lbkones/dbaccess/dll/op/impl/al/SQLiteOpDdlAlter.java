package io.github.lbkones.dbaccess.dll.op.impl.al;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.pure.text.StrUtil;

/**
 * 复用标准增列、改名和删列语法，在发出 SQL 前拦截需要重建表的新增列约束。
 * 实例仅在本次 DDL 操作中使用，连接由上下文持有。
 */
public class SQLiteOpDdlAlter extends AbstractOpDdlAlter {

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
     * 校验增量补列的限制，避免执行一部分变更后才发现需要重建表。
     *
     * @param field 新增列模型，不能为空
     * @return 使用当前表名和列定义生成的 ALTER TABLE
     * @throws io.github.lbkones.common.exception.EasyException 新列含 SQLite 禁止直接追加的约束时抛出
     */
    @Override
    public String addColumn(DDLFieldInfo field) {
        CheckUtils.checkTrue(field.isPrimary() || field.isAutoIncrement() || field.isUnique()
                        || field.isDefTime() || "stored".equalsIgnoreCase(field.getGeneratedAlwaysAsModel()),
                "SQLite 需要通过重建表添加该列 " + field.getName());
        CheckUtils.checkTrue(field.isNotNull() && StrUtil.isBlank(field.getDef()) && field.getDefNum() == -1
                        && StrUtil.isBlank(field.getGeneratedAlwaysAs()),
                "SQLite 新增非空列必须指定默认值 " + field.getName());
        return super.addColumn(field);
    }
}
