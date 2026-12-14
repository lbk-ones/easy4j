package easy4j.infra.dbaccess.dll;

import java.util.List;

/**
 * 描述分布式键模型列的 SQL 参数、可用 Java 类型和键列资格。
 * 产品枚举持有不可变的字段定义，可同时供 DDL 渲染和 JDBC 元数据解析使用。
 */
public interface KeyModelFieldType extends FieldType {

    /**
     * 由产品枚举提供原生的 SQL 类型名。
     *
     * @return 大写的类型名
     */
    String name();

    /**
     * 返回无长度或精度参数的 SQL 类型名，供渲染器与其他字段类型枚举一致使用。
     *
     * @return 产品定义的标准类型名
     */
    @Override
    default String getFieldType() {
        return name();
    }

    /**
     * 指定类型声明需要渲染的参数。
     *
     * @return 无参数、长度或精度与小数位
     */
    Parameters getParameters();

    /**
     * 提供类型可接受的 Java 声明，首项用于 JDBC 类型反向映射。
     *
     * @return 非空的不可修改类型列表
     */
    List<Class<?>> getJavaTypes();

    /**
     * 直接复用键模型已经按优先级排列的类型列表。
     *
     * @return 产品定义的只读 Java 类型列表
     */
    @Override
    default List<Class<?>> javaTypes() {
        return getJavaTypes();
    }

    /**
     * 提供基础协议和驱动可能使用的兼容类型名。
     *
     * @return 不可修改的别名列表
     */
    List<String> getAliases();

    /**
     * 供公共名称索引读取键模型已经定义的协议别名。
     *
     * @return 产品定义的只读别名列表
     */
    @Override
    default List<String> aliases() {
        return getAliases();
    }

    /**
     * 判断该类型是否用于模型键和哈希分桶。
     *
     * @return 类型可以用作键列时返回真
     */
    boolean isKeyAllowed();

    /**
     * 在调用方给出的有序类型集合中按名称或别名查找。完整产品类型可直接使用枚举的名称索引。
     *
     * @param types 当前产品支持的类型
     * @param name 类型名称，可为空
     * @param <T> 产品枚举类型
     * @return 匹配的类型，未知时为空
     */
    static <T extends KeyModelFieldType> T findByName(T[] types, String name) {
        return new FieldTypeLookup<>(types, String::trim).byName(name);
    }

    /**
     * 按调用方给出的类型顺序查找可接收目标 Java 类型的列。完整产品类型可直接使用枚举的类型索引。
     *
     * @param types 当前产品支持的类型
     * @param javaType 实体属性的 Java 类型，可为空
     * @param <T> 产品枚举类型
     * @return 首个可接收该 Java 类型的枚举项，未匹配时为空
     */
    static <T extends KeyModelFieldType> T findByClass(T[] types, Class<?> javaType) {
        return new FieldTypeLookup<>(types).firstAssignable(javaType);
    }

    /**
     * 指定列类型 SQL 所需的参数，具体值由 DDL 字段模型和操作配置提供。
     */
    enum Parameters {
        NONE,
        LENGTH,
        PRECISION_SCALE
    }
}
