package io.github.lbkones.dbaccess.dll.op.impl.cc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.OpenGaussFieldType;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.pure.text.StrUtil;

/**
 * openGauss 通过序列类型提供自增值。仅在一次 DDL 操作中持有上下文，其他类型使用 PostgreSQL 映射。
 */
public class OpenGaussOpColumnConstraints extends PgOpColumnConstraints {

    /**
     * 限定此实现只处理已识别的 openGauss 产品。
     *
     * @param context 当前连接上下文
     * @return 产品为 openGauss 时返回真
     */
    @Override
    public boolean match(OpContext context) {
        return DbType.OPEN_GAUSS.getDb().equals(context.getDbType());
    }

    /**
     * 关闭 PostgreSQL 版本号触发的生成子句，由本类负责选择序列类型。
     *
     * @return 始终返回假
     */
    @Override
    protected boolean supportsGeneratedColumns() {
        return false;
    }

    /**
     * 同时覆盖实体推断和 JDBC 反向解析出的显式整数类型，避免丢失自增语义。
     * 对无法用序列类型表达的起点、步长和特殊约束，在发送 SQL 前报告字段名称。
     *
     * @param field 字段模型，必须已完成 Java 类型解析
     * @return 可用于 openGauss 建表的字段类型
     */
    @Override
    public String getDataType(DDLFieldInfo field) {
        CheckUtils.checkTrue(field.isUniqueNotNullDistinct() || StrUtil.isNotBlank(field.getGeneratedAlwaysAs()),
                "openGauss 需要显式定义该列的生成表达式或唯一性规则 " + field.getName());
        if (!field.isAutoIncrement()) {
            OpenGaussFieldType explicit = OpenGaussFieldType.getFromDataType(field.getDataType());
            return explicit == null ? super.getDataType(field) : explicit.getFieldType();
        }
        CheckUtils.checkTrue(field.getStartWith() > 1 || field.getStartWith() < 0 || field.getIncrement() != 1,
                "openGauss 自定义起点或步长需要单独创建序列 " + field.getName());
        OpenGaussFieldType type = OpenGaussFieldType.getByClass(field.getFieldClass());
        if (type == null) {
            throw new IllegalArgumentException("openGauss 自增列要求整数类型 " + field.getName());
        }
        return type.getFieldType();
    }
}
