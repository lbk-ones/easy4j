package io.github.lbkones.dbaccess.dll;

import lombok.Getter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Date;
import java.util.List;

/**
 * SQLite 普通表的列声明和 JDBC 反向映射。按类型亲和性选择存储类型，
 * 保留日期、布尔及定点数声明以便复制表结构时识别原始语义。
 */
@Getter
public enum SQLiteFieldType implements FieldType {
    INTEGER(Parameters.NONE, List.of("INT", "INT4", "MEDIUMINT"), int.class, Integer.class),
    BIGINT(Parameters.NONE, List.of("INT8", "UNSIGNED BIG INT"), long.class, Long.class, BigInteger.class),
    SMALLINT(Parameters.NONE, List.of("INT2"), short.class, Short.class),
    TINYINT(Parameters.NONE, List.of(), byte.class, Byte.class),
    BOOLEAN(Parameters.NONE, List.of("BOOL", "BIT"), boolean.class, Boolean.class),
    REAL(Parameters.NONE, List.of("DOUBLE", "DOUBLE PRECISION", "FLOAT"),
            double.class, Double.class, float.class, Float.class),
    DECIMAL(Parameters.PRECISION_SCALE, List.of("NUMERIC"), BigDecimal.class),
    TEXT(Parameters.NONE, List.of("CLOB", "JSON"), String.class, char.class, Character.class),
    VARCHAR(Parameters.LENGTH, List.of("CHARACTER VARYING", "VARYING CHARACTER", "NVARCHAR"), String.class),
    CHAR(Parameters.LENGTH, List.of("CHARACTER", "NCHAR"), String.class),
    BLOB(Parameters.NONE, List.of("BINARY", "VARBINARY"), byte[].class),
    DATETIME(Parameters.NONE, List.of("TIMESTAMP"), Date.class, Timestamp.class, LocalDateTime.class),
    DATE(Parameters.NONE, List.of(), java.sql.Date.class, LocalDate.class),
    TIME(Parameters.NONE, List.of(), Time.class, LocalTime.class);

    private static final FieldTypeLookup<SQLiteFieldType> TYPES =
            new FieldTypeLookup<>(values(), FieldTypeLookup::baseName);

    private final Parameters parameters;
    private final List<String> aliases;
    private final List<Class<?>> javaTypes;

    /**
     * 建立一次只读映射，字段推断和元数据解析共享同一组类型。
     *
     * @param parameters 建表需要的参数形式
     * @param aliases 可识别的驱动别名
     * @param javaTypes Java 字段类型，首项为反向映射结果
     */
    SQLiteFieldType(Parameters parameters, List<String> aliases, Class<?>... javaTypes) {
        this.parameters = parameters;
        this.aliases = aliases;
        this.javaTypes = List.of(javaTypes);
    }

    /**
     * 使用枚举名声明 SQLite 列。
     *
     * @return 不含参数的列类型名称
     */
    @Override
    public String getFieldType() {
        return name();
    }

    /**
     * 为索引提供可识别的等价声明。
     *
     * @return 只读别名列表
     */
    @Override
    public List<String> aliases() {
        return aliases;
    }

    /**
     * 提供建表推断候选项。
     *
     * @return 只读的 Java 类型列表
     */
    @Override
    public List<Class<?>> javaTypes() {
        return javaTypes;
    }

    /**
     * 从 JDBC 类型声明或别名还原列类型，忽略括号中的精度。
     *
     * @param dataType 允许为空的列类型名
     * @return 匹配结果，空值或未知名称返回 null
     */
    public static SQLiteFieldType getFromDataType(String dataType) {
        return TYPES.byName(dataType);
    }

    /**
     * 精确匹配优先，避免将时间或日期子类误判成普通时间戳。
     *
     * @param javaType 可为空的字段 Java 类型
     * @return 首选声明，无法推断时返回 null
     */
    public static SQLiteFieldType getByClass(Class<?> javaType) {
        return TYPES.byClass(javaType);
    }
}
