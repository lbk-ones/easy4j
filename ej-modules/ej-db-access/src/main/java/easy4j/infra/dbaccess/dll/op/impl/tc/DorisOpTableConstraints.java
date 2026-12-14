package easy4j.infra.dbaccess.dll.op.impl.tc;

import easy4j.infra.common.enums.DbType;
import easy4j.infra.dbaccess.dll.DorisFieldType;

/**
 * 为 Doris 表指定 UNIQUE KEY 模型及参与分桶的字段类型。
 * 本实例由操作选择器绑定到当前建表上下文。
 */
public class DorisOpTableConstraints extends AbstractKeyModelOpTableConstraints {

    /**
     * 注册 Doris 的键模型及字段类型查找规则。
     */
    public DorisOpTableConstraints() {
        super(DbType.DORIS, "UNIQUE KEY", DorisFieldType::getFromDataType);
    }
}
