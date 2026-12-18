package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.op.api.IOpContext;
import io.github.lbkones.dbaccess.dll.op.api.OpTableConstraints;
import io.github.lbkones.dbaccess.dll.op.impl.tc.MysqlOpTableConstraints;

import java.util.List;

/**
 * 模拟通过应用 SPI 新增的 MySQL 变种。只覆盖表选项，用以证明其他操作可复用基础方言。
 * 该提供者仅在测试类路径中注册，不保留任何上下文状态。
 */
public class TestDatabaseVariant implements DatabaseVariant {

    /**
     * 提供框架枚举之外的标识。
     *
     * @return 用于模拟驱动版本的特征名称
     */
    @Override
    public String dbType() {
        return "ej_test_variant";
    }

    /**
     * 复用 MySQL 的分页及列类型。
     *
     * @return 基础类型
     */
    @Override
    public DbType baseType() {
        return DbType.MYSQL;
    }

    /**
     * 只为表选项提供新实例，未处理的操作返回空值。
     *
     * @param operation 选择器请求的操作接口
     * @return 当前调用专用的表约束实现或空值
     */
    @Override
    public IOpContext createOperation(Class<? extends IOpContext> operation) {
        if (operation != OpTableConstraints.class) return null;
        return new MysqlOpTableConstraints() {
            /**
             * 使用可辨识的模拟引擎标记验证选择顺序。
             *
             * @return 测试表选项
             */
            @Override
            public List<String> getTableOptions() {
                return List.of("ENGINE=TEST");
            }
        };
    }
}
