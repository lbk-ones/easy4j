package io.github.lbkones.dbaccess.dll;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;

import java.util.List;

/**
 * 描述一个数据库列类型，供建表、实体字段推断和 JDBC 元数据反向映射共用。
 * 各产品枚举提供参数形式和匹配优先级，方言负责处理长度边界及特有约束。
 * 产品枚举在类初始化时建立只读索引，调用方仅在需要自定义候选顺序时使用静态查找方法。
 */
public interface FieldType {

    /**
     * 取得数据库识别的类型名，保留多词名称和类型自带的固定参数。
     *
     * @return SQL 类型名，可能与枚举常量名不同
     */
    String getFieldType();

    /**
     * 取得驱动或兼容协议可能报告的其他类型名。
     *
     * @return 只读别名列表，没有别名时返回空列表
     */
    default List<String> aliases() {
        return List.of();
    }

    /**
     * 取得带占位符的原始类型模板，供方言判断是否需要列参数。
     *
     * @return 原始模板，不使用模板时可为空字符串或 null
     */
    default String getFieldTypeTemplate() {
        String name = getFieldType();
        String arguments = switch (getParameters()) {
            case NONE -> "";
            case LENGTH, MEMBERS -> "({0})";
            case PRECISION_SCALE, OPTIONAL_PRECISION_SCALE -> "({0},{1})";
        };
        if (arguments.isEmpty()) {
            return "";
        }
        /*
         * MySQL 兼容协议的无符号修饰符位于精度声明之后。
         * 多词类型名中的其他空格属于名称本身。
         */
        String suffix = " UNSIGNED";
        if (name.endsWith(suffix)) {
            return name.substring(0, name.length() - suffix.length()) + arguments + suffix;
        }
        return name + arguments;
    }

    /**
     * 为 DDL 渲染选择模板，未声明模板时直接使用数据库类型名。
     *
     * @return 尚未填入列长和精度的 SQL 类型表达式
     */
    default String sqlTemplate() {
        return StrUtil.blankToDefault(getFieldTypeTemplate(), getFieldType());
    }

    /**
     * 取得当前类型声明的数据库版本要求。
     *
     * @return 产品版本说明，未标注时为空字符串
     */
    default String getSupportedVersions() {
        return "";
    }

    /**
     * 取得当前类型的用途及取值限制。
     *
     * @return 产品提供的类型说明，未标注时为空字符串
     */
    default String getDescription() {
        return "";
    }

    /**
     * 按产品声明顺序提供能映射到该列类型的 Java 类型。
     * 保留各枚举原有的数组、列表或单类型访问方法，统一读取时使用此方法。
     *
     * @return 只读类型列表，首项为反向映射的首选项
     */
    List<Class<?>> javaTypes();

    /**
     * 根据列类型还原 Java 声明，列宽等元数据引起的例外由方言处理。
     *
     * @return 首选 Java 类型，未声明映射时返回 null
     */
    default Class<?> preferredJavaType() {
        return ListTs.get(javaTypes(), 0);
    }

    /**
     * 声明生成列类型时需要填入的参数。固定精度已包含在类型名中的列无需再次传参。
     *
     * @return 列参数形式，默认无需追加
     */
    default Parameters getParameters() {
        return Parameters.NONE;
    }

    /**
     * 判断类型能否作为分析库的模型键和哈希分桶列。
     * 仅显式声明支持的类型可入选，关系库的主键资格由各自方言判断。
     *
     * @return 产品明确允许该类型作为模型键时返回真
     */
    default boolean isKeyAllowed() {
        return false;
    }

    /**
     * 从指定候选范围按 SQL 类型名或别名查找，忽略大小写和首尾空格。
     * 需要处理产品特有的列修饰符时使用对应枚举的 getFromDataType 方法。
     *
     * @param <T> 当前产品的字段类型
     * @param types 按优先级排列的非空引用数组，元素不能为 null
     * @param name 不含额外修饰符的类型名，可为空
     * @return 首个匹配项，名称为空或未命中时返回 null
     */
    static <T extends FieldType> T findByName(T[] types, String name) {
        return new FieldTypeLookup<>(types, String::trim).byName(name);
    }

    /**
     * 按调用方指定的候选顺序查找能接收目标 Java 类型的列。
     * 不额外提升精确匹配的优先级，完整产品的推断规则由对应枚举的 getByClass 方法维护。
     *
     * @param <T> 当前产品的字段类型
     * @param types 按优先级排列的非空引用数组，元素不能为 null
     * @param javaType 实体属性的 Java 类型，可为空
     * @return 首个可赋值的列类型，参数为空或未匹配时返回 null
     */
    static <T extends FieldType> T findByClass(T[] types, Class<?> javaType) {
        return new FieldTypeLookup<>(types).firstAssignable(javaType);
    }

    /**
     * 列类型的参数形式。长度和精度可使用默认值，枚举与集合的成员必须由字段声明。
     */
    enum Parameters {
        NONE,
        LENGTH,
        PRECISION_SCALE,
        MEMBERS,
        /*
         * 浮点数允许省略整个参数组，仅指定总位数时小数位为零。
         */
        OPTIONAL_PRECISION_SCALE
    }
}
