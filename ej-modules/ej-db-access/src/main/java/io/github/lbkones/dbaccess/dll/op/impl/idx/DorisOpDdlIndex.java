package io.github.lbkones.dbaccess.dll.op.impl.idx;

import io.github.lbkones.pure.jdbc.DbType;

/**
 * 在当前 DDL 上下文中将普通单列索引渲染为 Doris 的 INVERTED 索引。
 */
public class DorisOpDdlIndex extends AbstractSingleColumnOpDdlIndex {

    /**
     * 绑定 Doris 的索引方法。
     */
    public DorisOpDdlIndex() {
        super(DbType.DORIS, "INVERTED");
    }
}
