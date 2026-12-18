package easy4j.sca.test.scastorage;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import javax.sql.DataSource;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 按真实入口启动库存服务，使用随机回环端口和独立 H2，禁用外部注册和远端配置。
 * 每次验证结束后关闭应用上下文，释放连接池和嵌入式容器。
 */
class StartAppTest {

    /**
     * 确认启动注解和测试数据库连接同时生效，检查后归还连接。
     *
     * @throws SQLException 连接池无法提供测试数据库连接
     */
    @Test
    void startsWithIsolatedDataSource() throws SQLException {
        /*
         * 直接调用 main，避免 SpringBootTest 将测试类设为主类，导致启动注解中的服务名丢失。
         */
        try (var context = SpringApplication.from(StartApp::main).run(
                "--server.address=127.0.0.1", "--server.port=0",
                "--easy4j.nacos-config-enable=false", "--easy4j.nacos-discovery-enable=false",
                "--spring.cloud.sentinel.enabled=false", "--easy4j.disabled.db.autoddl=true",
                "--easy4j.data-source-url=jdbc:h2:mem:sca_storage@sa:", "--logging.level.root=WARN")
                .getApplicationContext()) {
            assertEquals("test-storage", context.getEnvironment().getProperty("spring.application.name"));
            try (var connection = context.getBean(DataSource.class).getConnection()) {
                assertEquals("jdbc:h2:mem:sca_storage", connection.getMetaData().getURL());
            }
        }
    }
}
