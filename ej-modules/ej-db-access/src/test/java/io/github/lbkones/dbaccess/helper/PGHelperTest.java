package io.github.lbkones.dbaccess.helper;

import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.orm.runner.SqlReplacer;
import io.github.lbkones.pure.jdbc.DbType;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PGobject;
import org.springframework.boot.test.context.FilteredClassLoader;

import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.sql.SQLFeatureNotSupportedException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 ORM 参数绑定和日志预览在有、无 PostgreSQL 驱动时的行为。
 * 驱动缺席的用例在独立类加载器中运行，结束时释放加载器。
 */
class PGHelperTest {

    /**
     * 让 ORM 的定义加载器看不到驱动。普通参数仍能预览，UUID 仍按不支持的类型处理，
     * 不能在日志中抛出绕过异常处理的类链接错误。
     *
     * @throws Exception 无法加载 ORM 或调用公开入口
     */
    @Test
    void worksWithoutPostgresDriver() throws Exception {
        URL classes = SqlReplacer.class.getProtectionDomain().getCodeSource().getLocation();
        /*
         * 仅替换线程上下文加载器无法拦截 instanceof 的类型解析，须重新加载 ORM 本身。
         */
        try (var parent = new FilteredClassLoader("org.postgresql", "io.github.lbkones.dbaccess");
             var loader = new URLClassLoader(new URL[]{classes}, parent)) {
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("org.postgresql.util.PGobject"));
            var replace = loader.loadClass(SqlReplacer.class.getName()).getMethod(
                    "replacePlaceholders", String.class, List.class, loader.loadClass(Dialect.class.getName()));
            assertEquals("select 'a''b', 2", replace.invoke(null, "select ?, ?", List.of("a'b", 2), null));
            var failure = assertThrows(InvocationTargetException.class,
                    () -> replace.invoke(null, "select ?", List.of(UUID.randomUUID()), null));
            assertInstanceOf(IllegalArgumentException.class, failure.getCause());

            var helper = loader.loadClass(PGHelper.class.getName());
            var wrap = helper.getMethod("wrap", String.class, Object.class);
            helper.getField("DB_TYPE").set(null, DbType.H2.getDb());
            Object value = Map.of("id", 1);
            assertSame(value, wrap.invoke(null, "jsonb", value));

            /*
             * 只有实际请求绑定 PostgreSQL 专用值时才提示所缺依赖，空值仍可透传。
             */
            helper.getField("DB_TYPE").set(null, DbType.POSTGRE_SQL.getDb());
            assertNull(wrap.invoke(null, "jsonb", null));
            var missing = assertThrows(InvocationTargetException.class, () -> wrap.invoke(null, "jsonb", value));
            assertInstanceOf(SQLFeatureNotSupportedException.class, missing.getCause().getCause());
            assertTrue(missing.getCause().getMessage().contains("org.postgresql:postgresql"));
        }
    }

    /**
     * 已有 JSON 文本应原样绑定，对象应序列化一次。日志复用字符串转义和空值规则。
     * 测试结束后恢复原有数据库类型。
     */
    @Test
    void preservesPostgresTypesAndValues() {
        String original = PGHelper.DB_TYPE;
        try {
            PGHelper.DB_TYPE = DbType.POSTGRE_SQL.getDb();
            assertNull(PGHelper.wrap("jsonb", null));
            String text = "{ \"name\": \"O'Brien\" }";
            var json = assertInstanceOf(PGobject.class, PGHelper.wrap("json", text));
            var jsonb = assertInstanceOf(PGobject.class, PGHelper.wrap("jsonb", Map.of("id", 1)));
            assertEquals("json", json.getType());
            assertEquals(text, json.getValue());
            assertEquals("jsonb", jsonb.getType());
            assertEquals("{\"id\":1}", jsonb.getValue());
            assertEquals("select '{ \"name\": \"O''Brien\" }', NULL",
                    SqlReplacer.replacePlaceholders("select ?, ?", List.of(json, new PGobject()), null));
        } finally {
            PGHelper.DB_TYPE = original;
        }
    }
}
