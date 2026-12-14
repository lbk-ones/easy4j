package easy4j.infra.dbaccess.dll;

import lombok.Getter;

/**
 * 维护 openGauss 通过隐式序列提供的自增类型。普通类型继续使用兼容的 PostgreSQL 类型定义。
 */
@Getter
public enum OpenGaussFieldType {
    SMALLSERIAL(short.class, Short.class),
    SERIAL(int.class, Integer.class),
    BIGSERIAL(long.class, Long.class);

    private static final OpenGaussFieldType[] TYPES = values();

    private final Class<?> primitiveType;
    private final Class<?> javaType;

    /**
     * 绑定自增列使用的有符号整数类型。
     *
     * @param primitiveType 整数基本类型
     * @param javaType 对应的包装类型
     */
    OpenGaussFieldType(Class<?> primitiveType, Class<?> javaType) {
        this.primitiveType = primitiveType;
        this.javaType = javaType;
    }

    /**
     * 查找显式声明的 openGauss 序列类型。
     *
     * @param dataType 不含参数的 SQL 类型名，可为空
     * @return 匹配的序列类型，未知时为空
     */
    public static OpenGaussFieldType getFromDataType(String dataType) {
        for (OpenGaussFieldType type : TYPES) {
            if (type.name().equalsIgnoreCase(dataType)) {
                return type;
            }
        }
        return null;
    }

    /**
     * 根据 Java 整数类型选取匹配位宽的隐式序列。
     *
     * @param javaType 实体字段的 Java 类型，可为空
     * @return 匹配的序列类型，非受支持整数类型时为空
     */
    public static OpenGaussFieldType getByClass(Class<?> javaType) {
        for (OpenGaussFieldType type : TYPES) {
            if (type.primitiveType == javaType || type.javaType == javaType) {
                return type;
            }
        }
        return null;
    }
}
