package io.github.lbkones.dbaccess.helper;

import org.postgresql.util.PGobject;
import org.springframework.util.ClassUtils;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;

/**
 * 供 ORM 和 MyBatis-Plus 按需读写 PostgreSQL 专用参数。
 * 驱动可用性随本类的加载器确定，不读取数据源配置，也不在线程间共享可变的参数对象。
 */
public final class PgObjectSupport {

    private static final boolean AVAILABLE = ClassUtils.isPresent(
            "org.postgresql.util.PGobject", PgObjectSupport.class.getClassLoader());

    /**
     * 仅提供静态参数转换方法。
     */
    private PgObjectSupport() {
    }

    /**
     * 为一次 JDBC 绑定创建带有指定数据库类型的参数，保留调用方提供的原始文本。
     *
     * @param type PostgreSQL 类型名，例如 json 或 jsonb
     * @param value 已完成序列化的文本，允许为空
     * @return 可直接传给 JDBC 的独立 PGobject 实例
     * @throws SQLException 缺少 PostgreSQL 驱动或驱动拒绝参数值
     */
    public static Object create(String type, String value) throws SQLException {
        if (!AVAILABLE) {
            throw new SQLFeatureNotSupportedException("绑定 PostgreSQL 参数需要 JDBC 驱动 org.postgresql:postgresql");
        }
        PGobject parameter = new PGobject();
        parameter.setType(type);
        parameter.setValue(value);
        return parameter;
    }

    /**
     * 提取 PostgreSQL 参数的文本供日志预览，不改变实际绑定的对象。
     *
     * @param parameter 任意 JDBC 参数，允许为空
     * @return PGobject 及其子类的文本值（可能为空），其他参数原样返回
     */
    public static Object unwrap(Object parameter) {
        /*
         * 必须先判断驱动是否存在。缺少驱动时，单独执行 instanceof 也会触发类解析。
         */
        return AVAILABLE && parameter instanceof PGobject pg ? pg.getValue() : parameter;
    }
}
