package io.github.lbkones.dbaccess.dll.op.impl.cc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.op.OpContext;

/**
 * MariaDB 沿用 MySQL 的列声明、长度和约束规则，单独处理驱动返回的 JSON 存储类型。
 * 每次由变种工厂创建，绑定当前建表上下文。
 */
public class MariaDBOpColumnConstraints extends MysqlOpColumnConstraints {

    /**
     * 仅匹配已识别为 MariaDB 的连接。
     *
     * @param context 当前建表上下文
     * @return 产品匹配时返回真
     */
    @Override
    public boolean match(OpContext context) {
        return DbType.MARIADB.getDb().equals(context.getDbType());
    }

    /**
     * MariaDB 会将 JSON 列报告为 LONGTEXT，预览时按目标声明单向匹配。
     *
     * @param actual 驱动读取并标准化后的类型
     * @param desired 模型生成并标准化后的类型
     * @return 类型相同或数据库已使用对应存储类型时返回真
     */
    @Override
    public boolean sameDataType(String actual, String desired) {
        return super.sameDataType(actual, desired)
                || ("JSON".equals(desired) && "LONGTEXT".equals(actual));
    }
}
