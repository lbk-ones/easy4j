package io.github.lbkones.dbaccess.dll.op.impl.cc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.DorisFieldType;

/**
 * 使用 Doris 类型枚举渲染当前操作的列定义和约束。
 */
public class DorisOpColumnConstraints extends AbstractKeyModelOpColumnConstraints {

    /**
     * 注册 Doris 的列类型及自增起点规则。
     */
    public DorisOpColumnConstraints() {
        super(DbType.DORIS, DorisFieldType::getFromDataType, DorisFieldType::getByClass,
                DorisFieldType.VARCHAR_LIMIT, true);
    }
}
