package io.github.lbkones.dbaccess.dll.op.impl.tc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.StarRocksFieldType;

/**
 * 为 StarRocks 表指定 PRIMARY KEY 模型及参与分桶的字段类型。
 * 本实例由操作选择器绑定到当前建表上下文。
 */
public class StarRocksOpTableConstraints extends AbstractKeyModelOpTableConstraints {

    /**
     * 注册 StarRocks 的键模型及字段类型查找规则。
     */
    public StarRocksOpTableConstraints() {
        super(DbType.STARROCKS, "PRIMARY KEY", StarRocksFieldType::getFromDataType);
    }
}
