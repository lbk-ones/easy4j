package easy4j.module.jpa;

import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import org.hibernate.community.dialect.DerbyDialect;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.hibernate.SpringSessionContext;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 通过启动环境核对 JPA 默认方言、会话上下文和建表开关，不连接真实数据库。
 */
class JpaEnvironmentTest {

    /**
     * Hibernate 7 将 Derby 方言移到社区模块，事务会话仍需由 Spring 7 提供。
     * 两个方言配置必须使用相同的可加载类名。
     */
    @Test
    void resolvesDerbyDialectAndSpringSessionContext() {
        var env = new MockEnvironment().withProperty(SysConstant.DB_URL_STR, "jdbc:derby:memory:test");
        var processor = new JpaEnvironment();
        processor.configEnvironment = env;
        try (var ignored = Easy4j.useEnvironment(env)) {
            var defaults = processor.getProperties();
            assertEquals(DerbyDialect.class.getName(), defaults.getProperty(SysConstant.SPRING_JPA_DATABASE_PLATFORM));
            assertEquals(DerbyDialect.class.getName(),
                    defaults.getProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT));
            assertEquals(SpringSessionContext.class.getName(),
                    defaults.getProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_CURRENT_SESSION_CONTEXT_CLASS));
        }
    }

    /**
     * 未指定全局开关时沿用更新策略，禁用后所有自动生成入口都应关闭。
     */
    @Test
    void disablesHibernateSchemaUpdates() {
        var env = new MockEnvironment().withProperty(SysConstant.DB_URL_STR, "jdbc:h2:mem:test");
        var processor = new JpaEnvironment();
        processor.configEnvironment = env;
        try (var ignored = Easy4j.useEnvironment(env)) {
            var defaults = processor.getProperties();
            assertEquals("update", defaults.getProperty(SysConstant.SPRING_JPA_HIBERNATE_DDL_AUTO));
            env.setProperty(SysConstant.DISABLED_DB_AUTO_DDL, "true");
            var disabled = processor.getProperties();
            assertEquals("none", disabled.getProperty(SysConstant.SPRING_JPA_HIBERNATE_DDL_AUTO));
            assertEquals("none", disabled.getProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_HBM2DDL_AUTO));
            assertEquals("false", disabled.getProperty(SysConstant.SPRING_JPA_GENERATE_DDL));
        }
    }
}
