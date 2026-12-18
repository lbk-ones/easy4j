package io.github.lbkones.dbaccess.dll.op.impl.idx;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Map;

/**
 * 将普通单列索引转换为产品指定的索引方法，拒绝不能等价表示的唯一及复合索引。
 * 索引名、列名和限定表名由基础渲染器统一处理。
 */
abstract class AbstractSingleColumnOpDdlIndex extends AbstractOpDdlIndex {

    private final DbType product;
    private final String method;

    /**
     * 绑定当前渲染器对应的产品和索引方法。
     *
     * @param product 需要适配的数据库产品
     * @param method 单列普通索引的目标索引方法
     */
    protected AbstractSingleColumnOpDdlIndex(DbType product, String method) {
        this.product = product;
        this.method = method;
    }

    /**
     * 判断是否可使用当前产品的索引语法。
     *
     * @param context 当前数据库上下文
     * @return 识别为本产品时返回真
     */
    @Override
    public boolean match(OpContext context) {
        return product.getDb().equals(context.getDbType());
    }

    /**
     * 将索引方法置于列列表之后。
     *
     * @return 分析库的索引模板
     */
    @Override
    public String getTemplate() {
        return "create index [INDEX_NAME] ON [TABLE_NAME] ([COLUMNS]) [USING]";
    }

    /**
     * 校验该索引可等价转换为当前产品的单列索引。
     *
     * @param index 当前表关联的索引模型
     * @return 校验后补齐索引方法的模板参数
     */
    @Override
    public Map<String, String> getTemplateParams(DDLIndexInfo index) {
        Map<String, String> params = super.getTemplateParams(index);
        boolean ordinary = index.getType() == null || index.getType() == IndexType.BTREE
                || index.getType() == IndexType.MYSQL_BTREE;
        CheckUtils.checkTrue(!ordinary || index.getKeys().length != 1 || StrUtil.isNotBlank(indexTypeName(index))
                        || index.getArgs() != null && index.getArgs().length > 0
                        || StrUtil.isNotBlank(index.getUsing()) && !method.equalsIgnoreCase(index.getUsing()),
                product + " 只能直接转换单列普通索引 " + params.get(INDEX_NAME));
        params.put(USING, "USING " + method);
        return params;
    }
}
