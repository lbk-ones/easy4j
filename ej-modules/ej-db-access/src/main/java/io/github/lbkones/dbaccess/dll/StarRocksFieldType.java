package io.github.lbkones.dbaccess.dll;

import lombok.Getter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;

/**
 * 维护 StarRocks 可由实体和元数据生成的列类型及驱动别名。
 * 枚举声明顺序保证普通字符串推断为 VARCHAR，Java Date 推断为 DATETIME。
 */
@Getter
public enum StarRocksFieldType implements FieldType {
    BOOLEAN(Parameters.NONE, true, List.of("BOOL", "BIT"), boolean.class, Boolean.class),
    TINYINT(Parameters.NONE, true, List.of(), byte.class, Byte.class),
    SMALLINT(Parameters.NONE, true, List.of(), short.class, Short.class),
    INT(Parameters.NONE, true, List.of("INTEGER", "MEDIUMINT"), int.class, Integer.class),
    BIGINT(Parameters.NONE, true, List.of(), long.class, Long.class),
    LARGEINT(Parameters.NONE, true, List.of(), BigInteger.class),
    FLOAT(Parameters.NONE, false, List.of(), float.class, Float.class),
    DOUBLE(Parameters.NONE, false, List.of(), double.class, Double.class),
    DECIMAL(Parameters.PRECISION_SCALE, false, List.of(), BigDecimal.class),
    VARCHAR(Parameters.LENGTH, true, List.of(), String.class),
    CHAR(Parameters.LENGTH, true, List.of(), String.class, char.class, Character.class),
    STRING(Parameters.NONE, false, List.of("TINYTEXT", "TEXT", "MEDIUMTEXT", "LONGTEXT"), String.class),
    DATETIME(Parameters.NONE, true, List.of("TIMESTAMP", "DATETIMEV2"), Date.class, LocalDateTime.class),
    DATE(Parameters.NONE, true, List.of("DATEV2"), Date.class, LocalDate.class),
    JSON(Parameters.NONE, false, List.of(), String.class);

    /*
     * STRING 的 JDBC 等价宽度，也是框架沿用的可移植 VARCHAR 长度。
     */
    public static final int STRING_LENGTH = 65533;

    private static final FieldTypeLookup<StarRocksFieldType> TYPES =
            new FieldTypeLookup<>(values(), String::trim);

    private final Parameters parameters;
    private final boolean keyAllowed;
    private final List<Class<?>> javaTypes;
    private final List<String> aliases;

    /**
     * 记录类型渲染方式和元数据映射。
     *
     * @param parameters 类型声明需要的参数
     * @param keyAllowed 是否可作为模型键和分桶键
     * @param aliases 从兼容库或驱动读取时接受的类型名
     * @param javaTypes 支持的 Java 类型，第一项用于反向映射
     */
    StarRocksFieldType(Parameters parameters, boolean keyAllowed, List<String> aliases, Class<?>... javaTypes) {
        this.parameters = parameters;
        this.keyAllowed = keyAllowed;
        this.javaTypes = List.of(javaTypes);
        this.aliases = aliases;
    }

    /**
     * StarRocks 列类型直接使用枚举常量名，参数由键模型建表器追加。
     *
     * @return 不含长度或精度的原生 SQL 类型名
     */
    @Override
    public String getFieldType() {
        return name();
    }

    /**
     * 共享产品声明的只读类型列表，保持 Java 类型推断的优先级。
     *
     * @return 首项用于反向映射的 Java 类型列表
     */
    @Override
    public List<Class<?>> javaTypes() {
        return javaTypes;
    }

    /**
     * 提供 MySQL 兼容协议可能返回的其他名称，供公共索引识别。
     *
     * @return 只读的驱动别名列表，没有别名时为空列表
     */
    @Override
    public List<String> aliases() {
        return aliases;
    }

    /**
     * 查找 StarRocks 原生类型及兼容别名。
     *
     * @param dataType 不含长度或精度参数的类型名，可为空
     * @return 匹配的 StarRocks 类型，未知时为空
     */
    public static StarRocksFieldType getFromDataType(String dataType) {
        return TYPES.byName(dataType);
    }

    /**
     * 在没有显式列类型时按 Java 声明推断。
     *
     * @param javaType 字段 Java 类型，可为空
     * @return 可表达该 Java 类型的 StarRocks 类型，未知时为空
     */
    public static StarRocksFieldType getByClass(Class<?> javaType) {
        return TYPES.firstAssignable(javaType);
    }
}
