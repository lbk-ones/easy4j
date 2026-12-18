package io.github.lbkones.dbaccess.dll.op.impl.cc;

import io.github.lbkones.dbaccess.jdbc.DDL;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.SQLiteFieldType;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Map;

/**
 * 将实体推断为 SQLite 普通表列，处理内联自增主键、默认时间和生成列。
 * 实例仅在本次 DDL 操作中使用，连接由上下文持有。
 */
public class SQLiteOpColumnConstraints extends AbstractOpColumnConstraints {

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
     * 自增列必须是单列整数主键。文本和 JSON 统一采用 TEXT，字节数组使用 BLOB。
     *
     * @param field 非空字段定义，来自实体或 JDBC 元数据
     * @return SQLite 可执行的列类型
     * @throws io.github.lbkones.common.exception.EasyException 无法推断列或自增配置不受支持时抛出
     */
    @Override
    public String getDataType(DDLFieldInfo field) {
        SQLiteFieldType type = SQLiteFieldType.getFromDataType(field.getDataType());
        if (field.isAutoIncrement()) {
            SQLiteFieldType javaType = SQLiteFieldType.getByClass(field.getFieldClass());
            boolean integer = javaType == SQLiteFieldType.INTEGER || javaType == SQLiteFieldType.BIGINT
                    || javaType == SQLiteFieldType.TINYINT || javaType == SQLiteFieldType.SMALLINT;
            boolean explicitTypeAllowed = StrUtil.isBlank(field.getDataType())
                    || type == SQLiteFieldType.INTEGER || type == SQLiteFieldType.BIGINT;
            CheckUtils.checkTrue(!integer || !explicitTypeAllowed || !field.isPrimary(),
                    "SQLite 自增列必须是整数主键 " + field.getName());
            CheckUtils.checkTrue(field.getIncrement() != 1 || field.getStartWith() < 0 || field.getStartWith() > 1,
                    "SQLite 自增列仅支持默认起点和步长 " + field.getName());
            return SQLiteFieldType.INTEGER.getFieldType();
        }
        if (field.isJson() || field.isLob()) {
            type = field.getFieldClass() == byte[].class ? SQLiteFieldType.BLOB : SQLiteFieldType.TEXT;
        } else if (type == null) {
            type = SQLiteFieldType.getByClass(field.getFieldClass());
        }
        CheckUtils.notNull(type, "SQLite 列类型 " + field.getName());
        return renderType(type, field, requestedLength(type, field));
    }

    /**
     * 追加 SQLite 特有的列约束，普通主键也显式标为非空以保持 ORM 的主键语义。
     *
     * @param field 非空字段定义
     * @return 供建表、补列和预览共用的约束片段
     * @throws io.github.lbkones.common.exception.EasyException 生成列使用非法模式或作为主键时抛出
     */
    @Override
    public Map<String, String> getTemplateParams(DDLFieldInfo field) {
        Map<String, String> params = super.getTemplateParams(field);
        if (field.isPrimary()) {
            params.put(NOT_NULL, "not null");
        }
        if (field.isAutoIncrement()) {
            params.put(PRIMARY_KEY, "primary key autoincrement");
        } else if (field.isDefTime() && !field.isPrimary()) {
            String expression = switch (getDataType(field)) {
                case "DATE" -> "current_date";
                case "TIME" -> "current_time";
                default -> "current_timestamp";
            };
            params.put(DEFAULT, "default " + expression);
        }
        if (StrUtil.isNotBlank(field.getGeneratedAlwaysAs())) {
            String mode = StrUtil.blankToDefault(field.getGeneratedAlwaysAsModel(), "virtual");
            CheckUtils.checkTrue(field.isPrimary() || !("stored".equalsIgnoreCase(mode) || "virtual".equalsIgnoreCase(mode)),
                    "SQLite 生成列要求非主键且模式为 STORED 或 VIRTUAL " + field.getName());
            params.remove(DEFAULT);
            params.put(BEFORE, DDL.generated(field.getGeneratedAlwaysAs(), mode, false));
            if (field.isGeneratedAlwaysAsNotNull()) {
                params.put(NOT_NULL, "not null");
            }
        }
        return params;
    }
}
