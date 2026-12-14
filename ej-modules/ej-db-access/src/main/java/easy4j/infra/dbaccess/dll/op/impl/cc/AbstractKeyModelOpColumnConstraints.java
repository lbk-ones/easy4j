package easy4j.infra.dbaccess.dll.op.impl.cc;

import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.header.CheckUtils;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.KeyModelFieldType;
import easy4j.infra.dbaccess.dll.MySQLFieldType;
import easy4j.infra.dbaccess.dll.op.OpContext;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Map;
import java.util.function.Function;

/**
 * 生成分布式键模型共有的列约束。产品提供自己的列类型枚举及自增能力。
 * 实例仅绑定一次 DDL 操作的上下文，渲染过程不修改调用方的字段模型。
 */
abstract class AbstractKeyModelOpColumnConstraints extends MysqlOpColumnConstraints {

    private final DbType product;
    private final Function<String, KeyModelFieldType> byName;
    private final Function<Class<?>, KeyModelFieldType> byClass;
    private final int varcharLimit;
    private final boolean supportsAutoStart;

    /**
     * 绑定列渲染所需的产品能力和类型映射。
     *
     * @param product 当前数据库产品
     * @param byName 产品枚举的类型名查询入口
     * @param byClass 产品枚举的 Java 类型推断入口
     * @param varcharLimit 超过该默认长度时改用长文本
     * @param supportsAutoStart 产品是否允许设置自增起点
     */
    protected AbstractKeyModelOpColumnConstraints(
            DbType product, Function<String, KeyModelFieldType> byName,
            Function<Class<?>, KeyModelFieldType> byClass, int varcharLimit, boolean supportsAutoStart) {
        this.product = product;
        this.byName = byName;
        this.byClass = byClass;
        this.varcharLimit = varcharLimit;
        this.supportsAutoStart = supportsAutoStart;
    }

    /**
     * 确认当前连接的产品与列渲染器对应。
     *
     * @param context 当前 DDL 操作上下文
     * @return 识别为本产品时返回真
     */
    @Override
    public boolean match(OpContext context) {
        return product.getDb().equals(context.getDbType());
    }

    /**
     * 依据产品枚举选择原生类型，并按字段定义补充长度或精度。
     *
     * @param field 实体或快照提供的非空字段定义
     * @return 可用于本产品的列类型 SQL
     * @throws IllegalArgumentException 类型无法转换或显式长度、精度不是数字时抛出
     */
    @Override
    public String getDataType(DDLFieldInfo field) {
        KeyModelFieldType type = resolveType(field);
        if (type.getParameters() == KeyModelFieldType.Parameters.NONE) {
            return type.getFieldType();
        }

        var config = getOpContext().getOpConfig();
        String[] attributes = field.getDataTypeAttr();
        boolean explicit = attributes != null && attributes.length > 0;
        int length = explicit ? Integer.parseInt(attributes[0]) : field.getDataLength();
        if (type.getParameters() == KeyModelFieldType.Parameters.PRECISION_SCALE) {
            length = length <= 0 ? config.getNumLengthDefaultLength() : length;
            int scale = explicit && attributes.length > 1 ? Integer.parseInt(attributes[1]) : field.getDataDecimal();
            if (!explicit && scale <= 0) {
                scale = config.getNumDecimalDefaultLength();
            }
            if (!explicit && length < scale) {
                scale = 0;
            }
            return type.getFieldType() + "(" + length + "," + scale + ")";
        }

        length = length <= 0 ? config.getStrDefaultLength() : length;
        /*
         * 沿用分析库原有的可移植长度上限，超过时使用该产品的长文本类型。
         */
        if (type == byName.apply("VARCHAR") && length > varcharLimit) {
            return byName.apply("STRING").getFieldType();
        }
        return type.getFieldType() + "(" + length + ")";
    }

    /**
     * 自增列使用产品要求的整数类型，其余字段使用显式类型、语义标记或 Java 声明推断。
     *
     * @param field 当前列定义
     * @return 产品枚举中选中的列类型
     * @throws IllegalArgumentException 显式声明的是产品无法等价映射的 MySQL 类型时抛出
     */
    private KeyModelFieldType resolveType(DDLFieldInfo field) {
        if (field.isAutoIncrement()) {
            Class<?> javaType = field.getFieldClass();
            boolean integral = javaType == Long.class || javaType == long.class
                    || javaType == Integer.class || javaType == int.class
                    || javaType == Short.class || javaType == short.class
                    || javaType == Byte.class || javaType == byte.class;
            CheckUtils.checkTrue(!integral || field.getIncrement() != 1 || field.getStartWith() < 0
                            || (field.getStartWith() > 1 && !supportsAutoStart),
                    product + " 自增列的整数类型、起点或步长不受支持 " + field.getName());
            return byName.apply("BIGINT");
        }
        String name = field.getDataType();
        if ("STRING".equalsIgnoreCase(name) || "BOOLEAN".equalsIgnoreCase(name)) {
            return byName.apply(name);
        }
        if (field.isJson()) {
            return byName.apply("JSON");
        }
        if (field.isLob()) {
            return byName.apply("STRING");
        }

        KeyModelFieldType type = byName.apply(name);
        if (type == null) {
            /*
             * 兼容从其他关系库带来的未知名称。已知但无法等价表达的 MySQL 类型显式报错，
             * 避免把二进制列、无符号列或成员集合静默转换为普通标量。
             */
            if (MySQLFieldType.getFromDataType(name) != null) {
                throw new IllegalArgumentException(product + " 无法直接映射列 " + field.getName() + " 的类型 " + name);
            }
            type = byClass.apply(field.getFieldClass());
        }
        CheckUtils.notNull(type, product + " 列类型 " + field.getName());
        return type;
    }

    /**
     * 生成列注释、默认值和自增约束。模型键由表约束实现单独渲染。
     *
     * @param field 需要生成列定义的字段
     * @return 本次列渲染独享的模板参数
     */
    @Override
    public Map<String, String> getTemplateParams(DDLFieldInfo field) {
        CheckUtils.checkTrue(field.isUnique() || field.isUniqueNotNullDistinct() || StrUtil.isNotBlank(field.getCheck())
                        || StrUtil.isNotBlank(field.getGeneratedAlwaysAs())
                        || (field.getConstraint() != null && field.getConstraint().length > 0),
                product + " 不支持直接转换该列的约束 " + field.getName());
        Map<String, String> params = super.getTemplateParams(field);
        var config = getOpContext().getOpConfig();
        params.remove(PRIMARY_KEY);
        if (field.isPrimary() || field.isAutoIncrement()) {
            params.put(NOT_NULL, "NOT NULL");
        }
        if (field.isAutoIncrement()) {
            params.remove(DEFAULT);
            String start = field.getStartWith() > 1 ? "(" + field.getStartWith() + ")" : "";
            params.put(AUTO_INCREMENT, "AUTO_INCREMENT" + start);
        } else if (params.containsKey(DEFAULT) && !field.isDefTime()) {
            /*
             * 保留基础实现选择的时间函数，对其他普通默认值沿用引号形式。
             */
            String value = params.get(DEFAULT).substring("default ".length());
            if (!value.startsWith("'")) {
                params.put(DEFAULT, "default " + config.wrapSingleQuote(value));
            }
        }
        return params;
    }
}
