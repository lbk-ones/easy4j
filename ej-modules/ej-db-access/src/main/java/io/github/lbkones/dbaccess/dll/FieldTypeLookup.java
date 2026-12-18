package io.github.lbkones.dbaccess.dll;

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * 按产品的枚举顺序建立 SQL 名称和 Java 类型索引。
 * 每个枚举在初始化时构建一次，之后只读共享，不缓存调用方传入的业务类。
 *
 * @param <T> 当前产品的字段类型
 */
final class FieldTypeLookup<T extends FieldType> {

    private final Map<String, T> names = MapUtil.newTreeMap(String.CASE_INSENSITIVE_ORDER);
    private final Map<Class<?>, T> classes = MapUtil.newLinkedHashMap();
    private final UnaryOperator<String> normalize;

    /**
     * 使用完整 SQL 名称建立索引，查询时仅忽略大小写。
     *
     * @param types 按优先级排列的产品类型，不能为空引用
     */
    FieldTypeLookup(T[] types) {
        this(types, UnaryOperator.identity());
    }

    /**
     * 对定义和查询使用同一套名称处理规则，避免精度参数或别名改变匹配顺序。
     *
     * @param types 按优先级排列的产品类型，不能为空引用
     * @param normalize 处理非空名称的无状态函数
     */
    FieldTypeLookup(T[] types, UnaryOperator<String> normalize) {
        this.normalize = normalize;
        /*
         * 同一名称、别名或 Java 类型可能属于多个枚举项。保留首项，
         * 并让父类匹配也按首次出现的顺序遍历，例如 MySQL 优先选择 TIMESTAMP。
         */
        for (T type : types) {
            names.putIfAbsent(normalize.apply(type.getFieldType()), type);
            for (String alias : type.aliases()) {
                names.putIfAbsent(normalize.apply(alias), type);
            }
            for (Class<?> javaType : type.javaTypes()) {
                classes.putIfAbsent(javaType, type);
            }
        }
    }

    /**
     * 按 Oracle 和 Db2 的规则忽略精度参数，保留首个同名声明的优先级。
     *
     * @param name 非空的产品定义或驱动返回的类型名
     * @return 左括号之前的名称，无参数时返回去除首尾空白的名称
     */
    static String baseName(String name) {
        String trimmed = name.trim();
        int offset = trimmed.indexOf('(');
        return offset < 0 ? trimmed : trimmed.substring(0, offset);
    }

    /**
     * 查找原生 SQL 名称或别名。
     *
     * @param name 数据库类型名，可为空
     * @return 首个匹配项，空白或未知类型返回 null
     */
    T byName(String name) {
        return StrUtil.isBlank(name) ? null : names.get(normalize.apply(name));
    }

    /**
     * 解析 H2 和 SQL Server 的列声明。先保留完整多词类型名，
     * 只有未命中时才尝试去掉 IDENTITY 等附加声明。
     *
     * @param declaration 类型名或完整列类型声明，可为空
     * @return 首个匹配项，未知类型返回 null
     */
    T byDeclaration(String declaration) {
        T type = byName(declaration);
        if (type != null || StrUtil.isBlank(declaration)) {
            return type;
        }
        return byName(declaration.trim().split("\\s+", 2)[0]);
    }

    /**
     * 优先选择显式声明了目标类型的枚举项，再尝试可接收它的父类或接口。
     *
     * @param javaType 实体字段类型，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    T byClass(Class<?> javaType) {
        T exact = classes.get(javaType);
        return exact == null ? firstAssignable(javaType) : exact;
    }

    /**
     * 严格按声明顺序选择第一个可接收目标 Java 类型的列类型。
     *
     * @param javaType 实体字段类型，可为空
     * @return 首个可赋值的列类型，未命中时返回 null
     */
    T firstAssignable(Class<?> javaType) {
        if (javaType == null) {
            return null;
        }
        for (Map.Entry<Class<?>, T> entry : classes.entrySet()) {
            if (entry.getKey().isAssignableFrom(javaType)) {
                return entry.getValue();
            }
        }
        return null;
    }
}
