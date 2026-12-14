package easy4j.infra.dbaccess.dll;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;

import java.util.List;

/**
 * 描述一个数据库列类型，供建表、实体字段推断和 JDBC 元数据反向映射共用。
 * 各产品枚举提供类型定义和匹配优先级，长度、精度及键模型约束由对应的方言处理。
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
        return "";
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
}
