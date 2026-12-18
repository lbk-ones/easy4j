package io.github.lbkones.dbaccess.dll.op.impl.cc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.StarRocksFieldType;

/**
 * 使用 StarRocks 类型枚举渲染当前操作的列定义和约束。
 */
public class StarRocksOpColumnConstraints extends AbstractKeyModelOpColumnConstraints {

    private static final String STRING = StarRocksFieldType.STRING.getFieldType();
    private static final String STRING_VARCHAR = StarRocksFieldType.VARCHAR.getFieldType()
            + "(" + StarRocksFieldType.STRING_LENGTH + ")";

    /**
     * 注册 StarRocks 的列类型及自增起点规则。
     */
    public StarRocksOpColumnConstraints() {
        super(DbType.STARROCKS, StarRocksFieldType::getFromDataType, StarRocksFieldType::getByClass,
                StarRocksFieldType.STRING_LENGTH, false);
    }

    /**
     * StarRocks 驱动把 STRING 报告为 VARCHAR(65533)，判断差异时视为同一种列类型。
     *
     * @param actual 驱动报告的规范化类型，可为空
     * @param desired 期望的规范化类型，可为空
     * @return 两个类型相同或为 StarRocks 等价别名时返回真
     */
    @Override
    public boolean sameDataType(String actual, String desired) {
        return super.sameDataType(actual, desired)
                || (STRING.equals(desired) && STRING_VARCHAR.equals(actual))
                || (STRING.equals(actual) && STRING_VARCHAR.equals(desired));
    }
}
