package io.github.lbkones.dbaccess.dll;

import lombok.Getter;

import java.util.List;

/**
 * 维护 openGauss 通过隐式序列提供的自增类型。普通类型继续使用兼容的 PostgreSQL 类型定义。
 */
@Getter
public enum OpenGaussFieldType implements FieldType {
    SMALLSERIAL(short.class, Short.class),
    SERIAL(int.class, Integer.class),
    BIGSERIAL(long.class, Long.class);

    private static final FieldTypeLookup<OpenGaussFieldType> TYPES = new FieldTypeLookup<>(values());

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
     * openGauss 的序列名称与枚举常量名相同。
     *
     * @return 建表使用的序列类型名
     */
    @Override
    public String getFieldType() {
        return name();
    }

    /**
     * 按整数位宽同时支持基本类型和包装类型，原有访问方法继续分别返回两者。
     *
     * @return 基本类型在前的只读类型列表
     */
    @Override
    public List<Class<?>> javaTypes() {
        return List.of(primitiveType, javaType);
    }

    /**
     * 查找显式声明的 openGauss 序列类型。
     *
     * @param dataType 不含参数的 SQL 类型名，可为空
     * @return 匹配的序列类型，未知时为空
     */
    public static OpenGaussFieldType getFromDataType(String dataType) {
        return TYPES.byName(dataType);
    }

    /**
     * 根据 Java 整数类型选取匹配位宽的隐式序列。
     *
     * @param javaType 实体字段的 Java 类型，可为空
     * @return 匹配的序列类型，非受支持整数类型时为空
     */
    public static OpenGaussFieldType getByClass(Class<?> javaType) {
        return TYPES.byClass(javaType);
    }
}
