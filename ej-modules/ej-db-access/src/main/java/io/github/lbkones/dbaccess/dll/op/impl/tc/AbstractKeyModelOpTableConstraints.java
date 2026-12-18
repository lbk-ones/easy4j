package io.github.lbkones.dbaccess.dll.op.impl.tc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.FieldType;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.OpSelector;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * 生成键模型表共有的列顺序、表注释和分桶选项。产品提供有主键时的模型与可用键类型。
 * 键列必须是物理列前缀，且哈希分桶列须属于键。实例仅在本次 DDL 操作中使用。
 */
abstract class AbstractKeyModelOpTableConstraints extends AbstractOpTableConstraints {

    private final DbType product;
    private final String keyedModel;
    private final Function<String, ? extends FieldType> fieldType;

    /**
     * 绑定表约束使用的模型关键字和类型枚举。
     *
     * @param product 实际数据库产品
     * @param keyedModel 声明主键时使用的键模型关键字
     * @param fieldType 按列类型名称查询产品枚举项
     */
    protected AbstractKeyModelOpTableConstraints(
            DbType product,
            String keyedModel,
            Function<String, ? extends FieldType> fieldType) {
        this.product = product;
        this.keyedModel = keyedModel;
        this.fieldType = fieldType;
    }

    /**
     * 判断是否适用当前产品的建表规则。
     *
     * @param context 当前数据库上下文
     * @return 识别为本产品时返回真
     */
    @Override
    public boolean match(OpContext context) {
        return product.getDb().equals(context.getDbType());
    }

    /**
     * 主键按键序前置，无主键时挑选一个适合排序和分桶的列作为明细键。
     * 保持其余列的相对顺序，不修改实体映射及调用方提供的列表。
     *
     * @param fields 模型的原始列定义
     * @return 以键列开头的物理列列表
     * @throws IllegalArgumentException 缺少可用的键列
     */
    @Override
    public List<DDLFieldInfo> orderColumns(List<DDLFieldInfo> fields) {
        List<DDLFieldInfo> ordered = ListTs.newList();
        fields.stream().filter(DDLFieldInfo::isPrimary)
                .sorted(Comparator.comparingInt(DDLFieldInfo::getIndexSort)).forEach(ordered::add);
        var columns = OpSelector.selectOpCC(getOpContext());
        if (ordered.isEmpty()) {
            ordered.add(fields.stream().filter(field -> supportsKey(columns.getDataType(field)))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("明细表需要可排序和分桶的列")));
        } else {
            for (DDLFieldInfo key : ordered) {
                CheckUtils.checkTrue(!supportsKey(columns.getDataType(key)), "不支持的分析库键列类型 " + key.getName());
            }
        }
        for (DDLFieldInfo field : fields) {
            if (!field.isPrimary() && field != ordered.get(0)) ordered.add(field);
        }
        return ordered;
    }

    /**
     * 查询产品枚举，判断渲染后的类型是否可用于排序和哈希分桶。
     *
     * @param type 方言渲染后的列类型，可带长度或精度
     * @return 是否允许用作模型键
     */
    private boolean supportsKey(String type) {
        int parameter = type.indexOf('(');
        FieldType resolved = fieldType.apply(parameter < 0 ? type : type.substring(0, parameter));
        return resolved != null && resolved.isKeyAllowed();
    }

    /**
     * 键模型在建表括号外输出，不能额外拼接关系库的 CONSTRAINT 主键。
     *
     * @return 空的括号内约束列表
     */
    @Override
    public List<String> getTableConstraints() {
        return List.of();
    }

    /**
     * 按引擎、键模型、表注释、分桶顺序生成表选项。
     * 无主键使用允许重复记录的明细模型，副本数和桶数交由目标集群决定。
     *
     * @return 可直接拼接在列定义之后的有序 SQL 片段
     */
    @Override
    public List<String> getTableOptions() {
        OpContext context = getOpContext();
        var table = context.getDdlTableInfo();
        var fields = orderColumns(table.getFieldInfoList());
        CheckUtils.checkTrue(fields.stream().filter(DDLFieldInfo::isAutoIncrement).count() > 1,
                "分析库只允许一个自增列 " + table.getTableName());
        List<String> keys = fields.stream().filter(DDLFieldInfo::isPrimary)
                .map(field -> context.getOpConfig().getColumnNameAndEscape(field.getName(), context.getDialect(), false))
                .toList();
        String model = keyedModel;
        if (keys.isEmpty()) {
            model = "DUPLICATE KEY";
            keys = List.of(context.getOpConfig().getColumnNameAndEscape(fields.get(0).getName(), context.getDialect(), false));
        }
        List<String> options = ListTs.newList();
        options.add("ENGINE=OLAP");
        options.add(model + " (" + String.join(", ", keys) + ")");
        String comment = OpSelector.selectOpCreateTable(context).getTableComments();
        if (StrUtil.isNotBlank(comment)) options.add("COMMENT " + context.getOpConfig().wrapSingleQuote(comment));
        options.add("DISTRIBUTED BY HASH (" + String.join(", ", keys) + ")");
        return options;
    }
}
