package easy4j.module.jpa;

import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 核对 JPA 两种建表配置及生成开关在同一应用中保持一致。
 */
class JpaEnvironmentTest {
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
