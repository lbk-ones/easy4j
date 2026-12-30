package io.github.lbkones.ndbootstarter;

import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.knife4j.ControllerModule;
import io.github.lbkones.pure.net.HttpUtil;
import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

import javax.sql.DataSource;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 使用轻量 Starter 自带的应用入口验证无数据库服务及按需依赖，无需排除配置或外部服务。
 * 每次测试使用随机端口，结束后关闭容器和所有托管资源。
 */
class NoDataSourceStarterTest {

    /**
     * 防止新增功能通过传递依赖带回 JDBC、驱动、连接池或 Excel 组件，或在启动时强制创建数据源。
     * 同时验证无数据源应用不显式配置文档开关时也能读取标准 OpenAPI 文档。
     *
     * @throws Exception 文档请求失败时保留 MVC 调用上下文
     */
    @Test
    void startsWithoutJdbc() throws Exception {
        /*
         * 此测试没有显式引入驱动或 Excel 组件，应直接使用 Starter 的默认类路径。
         */
        for (String type : new String[]{"org.springframework.jdbc.core.JdbcTemplate", "org.h2.Driver",
                "com.mysql.cj.jdbc.Driver", "org.postgresql.Driver", "oracle.jdbc.OracleDriver",
                "com.ibm.db2.jcc.DB2Driver", "com.alibaba.excel.EasyExcel", "org.apache.poi.xssf.usermodel.XSSFWorkbook",
                "com.microsoft.sqlserver.jdbc.SQLServerDriver", "com.zaxxer.hikari.HikariDataSource",
                "com.alibaba.druid.pool.DruidDataSource", "io.minio.MinioClient",
                "io.github.lbkones.storage.minio.EasyMinio"}) {
            assertFalse(ClassUtils.isPresent(type, getClass().getClassLoader()), type);
        }
        try (var context = SpringApplication.run(EjSpringBootStarterApplication.class,
                "--server.port=0", "--server.address=127.0.0.1", "--easy4j.server-name=nd-test",
                "--management.endpoints.web.exposure.include=health,easy4jcache",
                "--logging.level.root=WARN")) {
            assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
            assertFalse(context.containsBean("sqlSessionFactory"));
            assertFalse(context.containsBean("requestLogCleanupScheduler"));
            assertFalse(context.containsBean("flyway"));

            /*
             * 使用实际的 MVC 消息转换器验证响应结构。仅检查 HTTP 状态码无法发现
             * 已生成的文档被再次编码为 JSON 字符串的问题。
             */
            var mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
            mvc.perform(get("/actuator/easy4jcache"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$").isMap());
            mvc.perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.openapi").isString())
                    .andExpect(jsonPath("$.paths").isMap());
        }
    }

    /**
     * 通过真实 Servlet 过滤器和消息转换器读取默认、分组两套文档。
     * 同时检查匿名访问被拒绝、认证后的媒体类型和 JSON、YAML 中的接口定义。
     *
     * @throws UncheckedIOException 请求文档失败或正文无法解码
     */
    @Test
    void servesAuthenticatedOpenApiDocuments() {
        /*
         * 将测试控制器作为附加启动源，明确主类以免 Maven 测试启动器的包名影响 ControllerModule 扫描。
         * 只绑定本机随机端口，用本次运行的临时密码覆盖文档默认凭据。
         */
        var app = new SpringApplication(EjSpringBootStarterApplication.class, SampleController.class);
        app.setMainApplicationClass(EjSpringBootStarterApplication.class);
        String password = UUID.randomUUID().toString();
        String auth = "Basic " + HttpHeaders.encodeBasicAuth("reader", password, StandardCharsets.UTF_8);
        try (var context = (ServletWebServerApplicationContext) app.run(
                "--server.port=0", "--server.address=127.0.0.1", "--easy4j.server-name=nd-docs",
                "--knife4j.basic.username=reader", "--knife4j.basic.password=" + password,
                "--logging.level.root=WARN")) {
            String root = "http://127.0.0.1:" + context.getWebServer().getPort() + "/v3/api-docs";
            var json = new JsonMapper();
            var yaml = new YAMLMapper();
            for (String group : List.of("", "/samples")) {
                /*
                 * 通过路径、中文摘要与模型引用检查实际文档内容，避免误把 Base64、
                 * JSON 字符串或统一异常响应当成有效的 OpenAPI 文档。
                 */
                assertDocument(json.readTree(readDocument(root + group, auth, MediaType.APPLICATION_JSON)));
                assertDocument(yaml.readTree(readDocument(root + ".yaml" + group, auth,
                        MediaType.parseMediaType("application/vnd.oai.openapi"))));
            }
        }
    }

    /**
     * 对同一个文档地址先匿名访问，再携带本次应用的临时凭据下载原始内容。
     *
     * @param url 本机文档地址
     * @param authorization 测试专用 Basic 凭据
     * @param expectedType Springdoc 所声明的文档类型
     * @return 未经字符串转换的文档字节
     * @throws UncheckedIOException 请求失败、超时或当前线程被中断
     */
    private byte[] readDocument(String url, String authorization, MediaType expectedType) {
        var request = HttpUtil.createGet(url).timeout(15_000);
        assertEquals(401, request.execute().getStatus(), url);
        var response = request.header(HttpHeaders.AUTHORIZATION, authorization).execute();
        assertEquals(200, response.getStatus(), url);
        var type = MediaType.parseMediaType(response.header(HttpHeaders.CONTENT_TYPE));
        assertTrue(expectedType.isCompatibleWith(type), () -> url + " 返回 " + type);
        return response.bodyBytes();
    }

    /**
     * 核对文档元信息、样例接口的请求与响应引用及关联模型。
     *
     * @param document 从 JSON 或 YAML 解析的文档根节点
     */
    private void assertDocument(JsonNode document) {
        assertTrue(document.path("openapi").asString().startsWith("3."));
        assertEquals("OpenApiDoc", document.at("/info/title").asString());
        var operation = document.at("/paths/~1samples/post");
        assertTrue(operation.isObject(), () -> "缺少笔记接口，已发现路径 " + document.path("paths").propertyNames());
        assertEquals("echoSample", operation.path("operationId").asString());
        assertEquals("回显笔记", operation.path("summary").asString());
        assertEquals("#/components/schemas/SampleNote",
                operation.at("/requestBody/content/application~1json/schema/$ref").asString());
        assertEquals("#/components/schemas/EasyResult",
                operation.at("/responses/200/content/application~1json/schema/$ref").asString());
        var schemas = document.at("/components/schemas");
        assertEquals("string", schemas.at("/SampleNote/properties/content/type").asString());
        assertEquals("string", schemas.at("/EasyResult/properties/code/type").asString());
        assertTrue(schemas.at("/EasyResult/properties/data").isObject());
        /*
         * 示例文本缺少引号时 Springdoc 会把整段内容回退成字符串。
         * 同时核对耗时的字符串类型，避免示例与 MVC 的 Long 精度策略不一致。
         */
        var example = schemas.at("/EasyResult/example");
        assertTrue(example.isObject());
        assertEquals("0", example.path("code").asString());
        assertTrue(example.path("cost").isString());
        assertEquals("250", example.path("cost").asString());
    }

    /**
     * 用于验证分组和模型的无状态样例控制器，只在测试类路径存在。
     */
    @RestController
    @RequestMapping("/samples")
    @ControllerModule(name = "samples", description = "samples")
    static class SampleController {

        /**
         * 使用业务应用常用的 EasyResult 包装响应，供 Springdoc 推断返回模型。
         *
         * @param note 客户端提交的笔记
         * @return 包含原笔记的成功响应
         */
        @Operation(operationId = "echoSample", summary = "回显笔记")
        @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
        public EasyResult<SampleNote> echo(@RequestBody SampleNote note) {
            return EasyResult.ok(note);
        }
    }
}
