package io.github.lbkones.dbaccess.dll.op.impl.idx;

import io.github.lbkones.pure.jdbc.DbType;

/**
 * 在当前 DDL 上下文中将普通单列索引渲染为 StarRocks 的 BITMAP 索引。
 */
public class StarRocksOpDdlIndex extends AbstractSingleColumnOpDdlIndex {

    /**
     * 绑定 StarRocks 的索引方法。
     */
    public StarRocksOpDdlIndex() {
        super(DbType.STARROCKS, "BITMAP");
    }
}
