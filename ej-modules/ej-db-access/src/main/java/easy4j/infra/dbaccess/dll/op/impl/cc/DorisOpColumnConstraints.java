package easy4j.infra.dbaccess.dll.op.impl.cc;

import easy4j.infra.common.enums.DbType;
import easy4j.infra.dbaccess.dll.DorisFieldType;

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
