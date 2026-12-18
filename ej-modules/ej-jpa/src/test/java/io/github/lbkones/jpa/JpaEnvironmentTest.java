package io.github.lbkones.jpa;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.hibernate.SpringSessionContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 通过启动环境核对 JPA 方言选择、会话上下文和建表开关，不连接真实数据库。
 */
class JpaEnvironmentTest {

    /**
     * H2 由 Hibernate 自动识别，事务会话由 Spring 7 提供。
     */
    @Test
    void leavesDialectDetectionToHibernate() {
        var env = new MockEnvironment().withProperty(SysConstant.DB_URL_STR, "jdbc:h2:mem:test");
        var processor = new JpaEnvironment();
        processor.configEnvironment = env;
        try (var ignored = Easy4j.useEnvironment(env)) {
            var defaults = processor.getProperties();
            assertNull(defaults.getProperty(SysConstant.SPRING_JPA_DATABASE));
            assertNull(defaults.getProperty(SysConstant.SPRING_JPA_DATABASE_PLATFORM));
            assertNull(defaults.getProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT));
            assertEquals(SpringSessionContext.class.getName(),
                    defaults.getProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_CURRENT_SESSION_CONTEXT_CLASS));
        }
    }

    /**
     * 自定义数据源可在没有 JDBC 地址的阶段配置方言，Easy4j 不覆盖业务指定的实现。
     */
    @Test
    void acceptsExplicitDialectWithoutJdbcUrl() {
        var env = new MockEnvironment().withProperty(SysConstant.SPRING_JPA_DATABASE_PLATFORM, "custom.Dialect");
        var processor = new JpaEnvironment();
        processor.configEnvironment = env;
        try (var ignored = Easy4j.useEnvironment(env)) {
            var defaults = processor.getProperties();
            assertNull(defaults.getProperty(SysConstant.SPRING_JPA_DATABASE_PLATFORM));
            assertNull(defaults.getProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT));
            assertEquals("custom.Dialect", env.getProperty(SysConstant.SPRING_JPA_DATABASE_PLATFORM));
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
