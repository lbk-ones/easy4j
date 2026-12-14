package easy4j.module.spring.boot;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.ClassUtils;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 使用轻量 Starter 自带的应用入口验证无数据库服务，无需排除配置或外部服务。
 * 每次测试使用随机端口，结束后关闭容器和所有托管资源。
 */
class NoDataSourceStarterTest {

    /**
     * 防止新增功能通过传递依赖带回 JDBC、驱动和连接池，或在启动时强制创建数据源。
     * 同时验证无数据源应用不显式配置文档开关时也能读取标准 OpenAPI 文档。
     *
     * @throws Exception 文档请求失败时保留 MVC 调用上下文
     */
    @Test
    void startsWithoutJdbc() throws Exception {
        for (String type : new String[]{"org.springframework.jdbc.core.JdbcTemplate", "org.h2.Driver",
                "com.mysql.cj.jdbc.Driver", "org.postgresql.Driver", "oracle.jdbc.OracleDriver",
                "com.microsoft.sqlserver.jdbc.SQLServerDriver", "com.zaxxer.hikari.HikariDataSource",
                "com.alibaba.druid.pool.DruidDataSource"}) {
            assertFalse(ClassUtils.isPresent(type, getClass().getClassLoader()), type);
        }
        try (var context = SpringApplication.run(EjSpringBootStarterApplication.class,
                "--server.port=0", "--server.address=127.0.0.1", "--easy4j.server-name=nd-test",
                "--logging.level.root=WARN")) {
            assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
            assertFalse(context.containsBean("sqlSessionFactory"));
            assertFalse(context.containsBean("requestLogCleanupScheduler"));
            assertFalse(context.containsBean("flyway"));

            /*
             * 使用实际的 MVC 消息转换器验证响应结构。仅检查 HTTP 状态码无法发现
             * 已生成的文档被再次编码为 JSON 字符串的问题。
             */
            MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build()
                    .perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.openapi").isString())
                    .andExpect(jsonPath("$.paths").isMap());
        }
    }
}
