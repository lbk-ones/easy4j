package io.github.lbkones.dbaccess.dll.op.impl.al;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;

/**
 * 生成 StarRocks 的普通列变更语句。实例仅持有本次表变更的上下文。
 */
public class StarRocksOpDdlAlter extends AbstractOpDdlAlter {

    /**
     * 限定变更规则适用的产品。
     *
     * @param context 当前连接对应的操作上下文
     * @return 识别为 StarRocks 时返回真
     */
    @Override
    public boolean match(OpContext context) {
        return DbType.STARROCKS.getDb().equals(context.getDbType());
    }

    /**
     * 按 StarRocks 列类型渲染普通补列，表键模型和自增列需单独迁移。
     *
     * @param field 当前缺失列的定义
     * @return 普通列新增语句
     */
    @Override
    public String addColumn(DDLFieldInfo field) {
        CheckUtils.checkTrue(field.isPrimary() || field.isAutoIncrement(),
                "StarRocks 已有表不能通过普通补列增加键列或自增列 " + field.getName());
        return super.addColumn(field);
    }
}
