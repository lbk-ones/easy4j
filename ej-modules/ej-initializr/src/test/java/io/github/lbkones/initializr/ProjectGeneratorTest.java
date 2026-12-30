package io.github.lbkones.initializr;

import tools.jackson.databind.json.JsonMapper;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 从交付给应用的类路径读取目录，验证全部预设能生成独立工程及其依赖配置。
 * 另模拟 IDE 跳过 Maven 资源处理的场景，核对两种启动方式生成的应用规则。
 */
class ProjectGeneratorTest {
    private final JsonMapper mapper = JsonMapper.shared();

    /**
     * IDEA 直接运行控制台时只有普通资源，仍应能初始化并生成与 Maven 构建一致的工程。
     * 仅在线程上下文隐藏规则归档，不移动编译目录的文件，结束后恢复原类加载器。
     *
     * @throws Exception 初始化器装配、工程渲染或归档读取失败
     */
    @Test
    void generatesApplicationGuidesWithoutMavenArchive() throws Exception {
        var request = new ProjectRequest("ej-spring-nd-boot-starter", "api", "org.demo", "sample",
                "1.0", "org.demo", 8080, "yaml", List.of(), List.of("crud"));
        var expected = new ProjectGenerator(mapper).render(request);
        var thread = Thread.currentThread();
        var original = thread.getContextClassLoader();
        String archive = "easy4j-initializr/application-guides.zip";
        try (var loader = new FilteredClassLoader(new ClassPathResource(archive))) {
            thread.setContextClassLoader(loader);
            assertFalse(new ClassPathResource(archive).exists());
            var generator = new ProjectGenerator(mapper);
            var files = generator.render(request);
            assertTrue(files.get("AGENTS.md").contains(".agents/skills/easy4j/SKILL.md"));
            assertTrue(files.containsKey(".agents/skills/job/SKILL.md"));
            assertEquals(expected, files);
        } finally {
            thread.setContextClassLoader(original);
        }
    }

    /**
     * 默认项目不带存储 SDK。显式选择后提供本地目录和旧 MinIO 参数说明，凭据由部署环境提供。
     *
     * @throws Exception 读取目录和模板失败
     */
    @Test
    void addsStorageOnlyWhenSelected() throws Exception {
        var generator = new ProjectGenerator(mapper);
        var enabled = List.of("ej-spring-boot-starter", "ej-spring-nd-boot-starter", "jpa-spring-boot-starter",
                "dubbo3-spring-boot-starter", "sca-spring-boot-starter");
        for (var entry : generator.catalog.starters.entrySet()) {
            var starter = entry.getValue();
            assertEquals(enabled.contains(entry.getKey()), starter.modules.contains("ej-storage"), entry.getKey());
            if (!starter.modules.contains("ej-storage")) {
                continue;
            }
            String template = starter.templates.keySet().iterator().next();
            var request = new ProjectRequest(entry.getKey(), template, "org.demo", "store",
                    "1.0", "org.demo", 8080, "yaml", List.of("ej-storage"), List.of());
            var files = generator.render(request);
            String pom = files.get("pom.xml");
            assertTrue(pom.contains("<artifactId>ej-storage</artifactId>"), entry.getKey());
            assertFalse(pom.contains("<groupId>io.minio</groupId>"));
            String config = files.get("src/main/resources/application.yaml");
            assertFalse(config.contains("minio-secret-key"));
            assertTrue(config.contains("local:${user.dir}/.easy4j-storage"));
            assertFalse(pom.contains("<artifactId>ej-sauth-admin</artifactId>"));
            assertTrue(files.get("README.md").contains("文件存储 · easy4j.storage.url"));
            assertTrue(files.get("README.md").contains("easy4j.minio-url"));
        }
    }

    /**
     * 带主库的应用可单独选择身份管理，图标存储仍需显式选择。两种配置均不内置管理员口令和签名密钥。
     *
     * @throws Exception 读取模板或解析配置失败
     */
    @Test
    void generatesIdentityServerForDatabaseStarters() throws Exception {
        var generator = new ProjectGenerator(mapper);
        var enabled = List.of("ej-spring-boot-starter", "jpa-spring-boot-starter",
                "dubbo3-spring-boot-starter", "sca-spring-boot-starter");
        for (var entry : generator.catalog.starters.entrySet()) {
            String id = entry.getKey();
            var starter = entry.getValue();
            assertEquals(enabled.contains(id), starter.features.contains("sauthAdmin"), id);
            if (!enabled.contains(id)) {
                continue;
            }
            /*
             * 用 Spring 的配置加载器还原两类文件，避免只匹配子串而漏掉错误层级。
             */
            for (String format : List.of("yaml", "properties")) {
                var files = generator.render(new ProjectRequest(id, starter.templates.keySet().iterator().next(),
                        "org.demo", "portal", "1.0", "org.demo", 8080, format,
                        List.of(), List.of("sauthAdmin", "crud")));
                String pom = files.get("pom.xml");
                assertTrue(pom.contains("<artifactId>ej-sauth-admin</artifactId>"));
                assertFalse(pom.contains("<artifactId>ej-storage</artifactId>"));
                var source = new ByteArrayResource(files.get("src/main/resources/application." + format)
                        .getBytes(StandardCharsets.UTF_8));
                var settings = "yaml".equals(format)
                        ? new YamlPropertySourceLoader().load("test", source).get(0)
                        : new PropertiesPropertySourceLoader().load("test", source).get(0);
                /*
                 * H2 标准标识列语法不被 Druid Wall 识别，选装认证表的示例使用 HikariCP。
                 */
                assertEquals("false", String.valueOf(settings.getProperty("easy4j.druid-enable")));
                assertEquals("true", String.valueOf(settings.getProperty("easy4j.sauth.oauth2.server-enabled")));
                assertEquals("true", String.valueOf(settings.getProperty("easy4j.sauth.rbac-enabled")));
                assertEquals("${CONSOLE_PASSWORD}", settings.getProperty("easy4j.console.password"));
                assertEquals("${SAUTH_JWT_SECRET}", settings.getProperty("easy4j.sauth.jwt-secret"));
                assertTrue(files.get("README.md").contains("/oauth2/login"));
                String requests = files.get("requests.http");
                assertTrue(requests.contains("POST http://localhost:8080/sauth/login"));
                assertTrue(requests.contains("client.global.set(\"noteToken\", response.body.data.token)"));
                assertEquals(6, requests.split("X-Access-Token: ").length);
            }
        }
    }

    /**
     * 标准应用同时开启迁移、配置订阅和注册发现时，两种格式都只需要 Easy4j 参数。
     *
     * @throws Exception 目录读取或配置解析失败
     */
    @Test
    void cloudAndFlywayUseEasy4jSettings() throws Exception {
        var generator = new ProjectGenerator(mapper);
        for (String format : List.of("yaml", "properties")) {
            var request = new ProjectRequest("ej-spring-boot-starter", "api", "org.demo", "demo-03",
                    "1.0", "org.demo", 8080, format, List.of(),
                    List.of("crud", "flyway", "cloudConfig", "cloudDiscovery"));
            var files = generator.render(request);
            assertTrue(files.get("pom.xml").contains("<artifactId>ej-bom-springboot</artifactId>"));
            String config = files.get("src/main/resources/application." + format);
            assertFalse(config.contains("spring:") || config.contains("spring.") || config.contains("server:"));
            var source = new ByteArrayResource(config.getBytes(StandardCharsets.UTF_8));
            var settings = "yaml".equals(format)
                    ? new YamlPropertySourceLoader().load("test", source).get(0)
                    : new PropertiesPropertySourceLoader().load("test", source).get(0);
            for (String key : List.of("flyway-enable", "nacos-config-enable", "nacos-discovery-enable",
                    "force-register-to-registry")) {
                assertEquals("true", String.valueOf(settings.getProperty("easy4j." + key)), key);
            }
            assertEquals("demo-03.yaml", settings.getProperty("easy4j.data-ids"));
            assertTrue(files.containsKey("src/main/resources/db/migration/h2/V1__init.sql"));
            assertFalse(files.containsKey("src/main/resources/schema.sql"));
        }
    }

    /**
     * 覆盖每个模板的两种配置格式，核对 Cloud 版本管理、驱动选择和升级指南，解压比较预览并验证 Spring 配置。
     *
     * @throws Exception 读取模板、解压或配置解析失败
     */
    @Test
    void templatesMatchArchiveInBothFormats() throws Exception {
        var generator = new ProjectGenerator(mapper);
        var catalog = generator.catalog;
        /*
         * 初始化器目录独立保存 Boot 版本。框架升级时同步检查生成工程的父 POM，
         * 避免仅更新框架 BOM 后，用户下载的工程仍由旧版 Boot 管理依赖。
         */
        assertEquals(SpringBootVersion.getVersion(), catalog.boot);
        assertEquals(8, catalog.starters.size());
        assertFalse(catalog.starters.containsKey("ej-initializr-spring-boot-starter"));
        for (var entry : catalog.starters.entrySet()) {
            assertTrue(entry.getValue().templates.size() >= 2);
            for (var template : entry.getValue().templates.entrySet()) {
                for (String format : List.of("yaml", "properties")) {
                    var request = new ProjectRequest(entry.getKey(), template.getKey(), "com.example", "demo-api",
                            "1.0", "com.example.demo", 9090, format, List.of(), template.getValue().selected);
                    var files = generator.render(request);
                    String pom = files.get("pom.xml");
                    assertEquals(1, catalog.starters.keySet().stream()
                            .filter(id -> pom.contains("<artifactId>" + id + "</artifactId>")).count());
                    assertFalse(pom.contains("ej-initializr"));
            assertFalse(pom.contains("<artifactId>ej-sauth-admin</artifactId>"));
                    assertFalse(pom.contains("<artifactId>ej-storage</artifactId>"));
                    assertFalse(pom.contains("<artifactId>ej-spring-cloud-seata</artifactId>"));
                    assertFalse(pom.contains("<artifactId>quartz</artifactId>"));
                    assertFalse(files.get("src/main/java/com/example/demo/AppApplication.java")
                            .contains("@EnableEasy4jSchedule"));
                    String parent = pom.substring(pom.indexOf("<parent>"), pom.indexOf("</parent>"));
                    assertTrue(parent.contains("<artifactId>spring-boot-starter-parent</artifactId>"));
                    assertTrue(parent.contains("<version>" + catalog.boot + "</version>"));
                    assertTrue(pom.contains("<java.version>17</java.version>"));
                    assertTrue(pom.contains("<easy4j.version>" + catalog.version + "</easy4j.version>"));
                    /*
                     * 预设工程中仅 SCA 应用和网关依赖 Cloud，其他模板应省略整段依赖管理。
                     */
                    boolean cloud = entry.getKey().startsWith("sca-");
                    assertEquals(cloud, pom.contains("<dependencyManagement>"), request.toString());
                    assertEquals(cloud, pom.contains("<artifactId>ej-bom-springboot</artifactId>"), request.toString());
                    assertEquals(cloud ? 2 : 1, StrUtil.splitLiteral(pom, "<scope>import</scope>").length);
                    /*
                     * 主库示例显式添加 H2，监控工程只引入模板选择的驱动，其他工程无需驱动。
                     */
                    boolean monitor = "ej-rpc-monitor-spring-boot-starter".equals(entry.getKey());
                    assertEquals("jdbc".equals(entry.getValue().variant),
                            pom.contains("<artifactId>h2</artifactId>"), request.toString());
                    assertEquals(monitor && "pg".equals(template.getKey()),
                            pom.contains("<artifactId>postgresql</artifactId>"), request.toString());
                    assertEquals(monitor && "mysql".equals(template.getKey()),
                            pom.contains("<artifactId>mysql-connector-j</artifactId>"), request.toString());
                    /*
                     * Boot 4.2 的父 POM 已管理 Commons Lang 3.21.0，保留原来的
                     * 3.18.0 覆盖会让独立工程回退，并阻止后续父 POM 更新生效。
                     */
                    assertFalse(pom.contains("<commons-lang3.version>"));
                    assertTrue(pom.contains("<artifactId>lombok-mapstruct-binding</artifactId>"));
                    assertTrue(pom.contains("<artifactId>mapstruct-processor</artifactId>"));
                    assertTrue(files.containsKey("src/main/java/com/example/demo/AppApplication.java"));
                    assertTrue(files.containsKey("src/main/java/com/example/demo/mapper/"));
                    assertEquals(request.features().contains("crud"), files.containsKey("requests.http"));
            assertFalse(files.getOrDefault("requests.http", "").contains("noteToken"));
                    assertTrue(files.get("AGENTS.md").contains(".agents/skills/easy4j/SKILL.md"));
                    /*
                     * 下载包离开框架仓库后仍需能打开迁移说明，避免仅在主仓库中保留相对链接。
                     */
                    String guide = ".agents/skills/easy4j/references/boot4.md";
                    assertTrue(files.get("README.md").contains(guide));
                    assertTrue(files.get(".agents/skills/easy4j/SKILL.md").contains("references/boot4.md"));
                    assertTrue(files.get(guide).contains("Spring Boot " + catalog.boot));
                    assertTrue(files.get(guide).contains("Easy4j " + catalog.version));
                    assertTrue(files.containsKey(".agents/skills/easy4j/references/startup.md"));
                    assertTrue(files.containsKey(".agents/skills/job/SKILL.md"));
                    assertFalse(files.containsKey("docs/ai/application-agents.md"));
                    var source = new ByteArrayResource(files.get("src/main/resources/application." + format)
                            .getBytes(StandardCharsets.UTF_8));
                    var settings = "yaml".equals(format)
                            ? new YamlPropertySourceLoader().load("test", source).get(0)
                            : new PropertiesPropertySourceLoader().load("test", source).get(0);
                    assertEquals("9090", settings.getProperty("easy4j.server-port").toString());
                    assertEquals("demo-api", settings.getProperty("easy4j.server-name"));
                    for (String key : List.of("server.port", "spring.application.name", "spring.flyway.enabled",
                            "spring.cloud.nacos.config.enabled", "spring.cloud.nacos.config.import-check.enabled",
                            "spring.cloud.nacos.discovery.enabled", "spring.cloud.nacos.discovery.register-enabled",
                            "seata.enabled", "knife4j.enable", "springdoc.api-docs.enabled")) {
                        assertNull(settings.getProperty(key), key);
                    }
                    byte[] bytes = generator.zip(request.artifact(), files);
                    var paths = new HashSet<String>();
                    try (var input = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                        for (var item = input.getNextEntry(); item != null; item = input.getNextEntry()) {
                            assertTrue(item.getName().startsWith("demo-api/"));
                            assertFalse(item.getName().contains(".."));
                            String path = item.getName().substring("demo-api/".length());
                            assertTrue(paths.add(path));
                            assertEquals(files.get(path), new String(input.readAllBytes(), StandardCharsets.UTF_8));
                        }
                    }
                    assertEquals(files.keySet(), paths);
                }
            }
        }
    }

    /**
     * 两种技术体系都使用相同的 TC 简写，按需引入对应的 Seata 模块，环境变量交给生成的应用解析。
     * 勾选文档只检查是否需要补充依赖，不能写入冗余的原生开关。
     *
     * @throws Exception 目录读取或配置解析失败
     */
    @Test
    void directSeataUsesEasy4jAddressInBothFormats() throws Exception {
        var generator = new ProjectGenerator(mapper);
        for (String starter : List.of("dubbo3-spring-boot-starter", "ej-spring-boot-starter",
                "sca-spring-boot-starter")) {
            boolean dubbo = starter.startsWith("dubbo3");
            String template = starter.equals("ej-spring-boot-starter") ? "api" : "local";
            for (String format : List.of("yaml", "properties")) {
                var files = generator.render(new ProjectRequest(starter, template, "org.demo", "demo",
                        "1.0", "org.demo", 8080, format, List.of(), List.of(dubbo ? "tc" : "cloudTc", "docs")));
                /*
                 * SCA 不再传递引入 Seata。勾选事务时，标准应用与 SCA 都需显式声明该模块。
                 */
                String seata = dubbo ? "ej-seata-dubbo3" : "ej-spring-cloud-seata";
                String dependency = "<artifactId>" + seata + "</artifactId>";
                assertEquals(2, StrUtil.splitLiteral(files.get("pom.xml"), dependency).length);
                assertTrue(files.get("README.md").contains("seata.client.undo.log-table"));
                var config = files.get("src/main/resources/application." + format);
                var source = new ByteArrayResource(config.getBytes(StandardCharsets.UTF_8));
                var settings = "yaml".equals(format)
                        ? new YamlPropertySourceLoader().load("test", source).get(0)
                        : new PropertiesPropertySourceLoader().load("test", source).get(0);
                assertEquals("${SEATA_TC:127.0.0.1:8091}", settings.getProperty("easy4j.seata-tc-url"));
                assertEquals("true", String.valueOf(settings.getProperty("easy4j.seata-enable")));
                assertNull(settings.getProperty("seata.service.grouplist.default"));
                assertNull(settings.getProperty("knife4j.enable"));
                assertNull(settings.getProperty("springdoc.api-docs.enabled"));
            }
        }
    }

    /**
     * 功能和用户手选同时需要的依赖只写一次，且原有 Spring 占位符不被求值。
     *
     * @throws Exception 读取模板失败
     */
    @Test
    void mergesFeaturesAndExplicitModules() throws Exception {
        var generator = new ProjectGenerator(mapper);
        var request = new ProjectRequest("dubbo3-spring-boot-starter", "provider", "com.example", "order-api",
                "1.0", "com.example.orders", 8081, "properties", List.of("ej-seata-dubbo3"),
                List.of("tc", "dnsConfig", "console", "mask", "crud"));
        var files = generator.render(request);
        var pom = files.get("pom.xml");
        assertEquals(2, pom.split("<artifactId>ej-seata-dubbo3</artifactId>").length);
        assertFalse(pom.contains("<artifactId>ej-console</artifactId>"));
        assertFalse(pom.contains("ej-spring-cloud"));
        String app = files.get("src/main/java/com/example/orders/AppApplication.java");
        assertTrue(app.contains("import io.github.lbkones.encryption.annotation.EnableEasy4jEncryption;"));
        assertTrue(app.contains("@EnableEasy4jEncryption"));
        var config = files.get("src/main/resources/application.properties");
        assertTrue(config.contains("easy4j.seata-enable=true"));
        assertTrue(config.contains("easy4j.console.password=${CONSOLE_PASSWORD}"));
        assertTrue(config.contains("easy4j.data-ids=order-api.yaml"));
    }

    /**
     * 轻量模板保留幂等和日志 API，但内存示例没有数据库供写操作使用。
     * 选择 Redis 后只恢复 Redis 可以支持的幂等注解。
     *
     * @throws Exception 模板目录读取失败
     */
    @Test
    void lightweightCrudOnlyUsesAvailableStorage() throws Exception {
        var generator = new ProjectGenerator(mapper);
        for (var features : List.of(List.of("crud"), List.of("crud", "redis"))) {
            var files = generator.render(new ProjectRequest("ej-spring-nd-boot-starter", "api",
                    "org.demo", "demo", "1.0", "org.demo", 8080, "yaml", List.of(), features));
            String controller = files.get("src/main/java/org/demo/controller/NoteController.java");
            assertEquals(features.contains("redis"), controller.contains("@WebIdempotent"));
            assertFalse(controller.contains("@RequestLog"));
            assertFalse(files.containsKey("src/main/resources/schema.sql"));
        }
    }

    /**
     * 四个应用启动器都内置标准可选模块，选中功能仅增加配置或示例。
     * 无数据源项目使用轻量启动注解，避免创建主库和基于主库的事务管理器。
     *
     * @throws Exception 模板目录读取失败
     */
    @Test
    void applicationStartersIncludeStandardModules() throws Exception {
        var generator = new ProjectGenerator(mapper);
        var standard = generator.catalog.starters.get("ej-spring-boot-starter").includes;
        for (String id : List.of("dubbo3-spring-boot-starter", "jpa-spring-boot-starter",
                "sca-spring-boot-starter", "ej-spring-nd-boot-starter")) {
            var starter = generator.catalog.starters.get(id);
            assertTrue(starter.includes.containsAll(standard), id);
            var files = generator.render(new ProjectRequest(id, starter.templates.keySet().iterator().next(),
                    "org.demo", "demo", "1.0", "org.demo", 8080, "yaml", List.of(),
                    List.of("console", "redis", "mask", "docs", "actuator")));
            for (String module : standard) {
                assertFalse(files.get("pom.xml").contains("<artifactId>" + module + "</artifactId>"), module);
            }
            String app = files.get("src/main/java/org/demo/AppApplication.java");
            assertEquals(id.equals("ej-spring-nd-boot-starter"), app.contains("@Easy4JStarterNd"));
        }
    }

    /**
     * 无主库的专用模板选装日志模块时，只声明一次依赖。两种配置均保留原有排除项，
     * 并跳过数据库日志和 ORM，响应式网关还应避免装配 MVC。
     *
     * @throws Exception 初始化目录或生成的应用配置读取失败
     */
    @Test
    void optionalLoggingPreservesApplicationsWithoutPrimaryDatabase() throws Exception {
        var generator = new ProjectGenerator(mapper);
        for (String id : List.of("sca-gateway-spring-boot-starter", "knife4j-nacos-aggregation-starter",
                "ej-rpc-monitor-spring-boot-starter")) {
            var starter = generator.catalog.starters.get(id);
            String template = starter.templates.keySet().iterator().next();
            for (String format : List.of("properties", "yaml")) {
                var files = generator.render(new ProjectRequest(id, template, "org.demo", "orders",
                        "1.0", "org.demo", 8080, format, List.of("ej-log"), List.of()));
                String pom = files.get("pom.xml");
                assertEquals(2, pom.split("<artifactId>ej-log</artifactId>").length);
                var source = new ByteArrayResource(files.get("src/main/resources/application." + format)
                        .getBytes(StandardCharsets.UTF_8));
                var settings = "yaml".equals(format)
                        ? new YamlPropertySourceLoader().load("test", source).get(0)
                        : new PropertiesPropertySourceLoader().load("test", source).get(0);
                String excluded = settings.getProperty("spring.autoconfigure.exclude").toString();
                assertTrue(excluded.startsWith(starter.config.get("spring.autoconfigure.exclude")));
                /*
                 * 用当前依赖的实际类型校验，防止目录与生成结果同时沿用旧包名而漏测。
                 */
                assertTrue(StrUtil.splitLiteralToList(excluded, SP.COMMA)
                        .contains(DataSourceAutoConfiguration.class.getName()));
                assertTrue(excluded.contains("io.github.lbkones.log.Config"));
                assertTrue(excluded.contains("io.github.lbkones.dbaccess.Config"));
                assertEquals(id.equals("sca-gateway-spring-boot-starter"),
                        excluded.contains("io.github.lbkones.webmvc.Config"));
            }
        }
    }

    /**
     * 检查四个带主库的应用均可选择内存调度，启用示例只额外引入 Quartz 运行时。
     * 两种配置格式都保留禁止内部建表的选择，避免生成项目为了运行示例创建系统表。
     * 验证示例保留默认的一片，且本机与远程两条入口都能识别控制台后续调整的分片。
     *
     * @throws Exception 初始化目录、生成工程或解析配置失败
     */
    @Test
    void scheduleAddsRuntimeAndSampleOnlyWhenSelected() throws Exception {
        var generator = new ProjectGenerator(mapper);
        var standard = generator.catalog.starters.get("ej-spring-boot-starter");
        assertTrue(standard.includes.containsAll(List.of("ej-schedule", "ej-registry", "ej-rpc")));
        assertFalse(generator.catalog.starters.get("ej-spring-nd-boot-starter").features.contains("schedule"));
        /*
         * 旧页面提交的显式 RPC 选择仍应通过校验，但不再产生重复 Maven 依赖。
         */
        var legacy = generator.render(new ProjectRequest("ej-spring-boot-starter", "minimal",
                "org.demo", "pulse", "1.0", "org.demo", 8080, "yaml", List.of("ej-rpc"), List.of()));
        assertFalse(legacy.get("pom.xml").contains("<artifactId>ej-rpc</artifactId>"));
        for (String id : List.of("ej-spring-boot-starter", "jpa-spring-boot-starter",
                "dubbo3-spring-boot-starter", "sca-spring-boot-starter")) {
            var starter = generator.catalog.starters.get(id);
            for (String format : List.of("yaml", "properties")) {
                var files = generator.render(new ProjectRequest(id, starter.templates.keySet().iterator().next(),
                        "org.demo", "pulse", "1.0", "org.demo", 8080, format,
                        List.of(), List.of("noDdl", "schedule")));
                String pom = files.get("pom.xml");
                assertFalse(pom.contains("spring-boot-starter-quartz"));
                assertTrue(pom.contains("<groupId>org.quartz-scheduler</groupId>"));
                assertEquals(2, pom.split("<artifactId>quartz</artifactId>").length);
                for (String provided : List.of("ej-schedule", "ej-rpc", "ej-registry")) {
                    assertFalse(pom.contains("<artifactId>" + provided + "</artifactId>"));
                }
                /*
                 * 入口注解由目录生成，任务类来自独立模板。两处都要引用调度模块当前的包名。
                 */
                String application = files.get("src/main/java/org/demo/AppApplication.java");
                assertTrue(application.contains("import io.github.lbkones.schedule.EnableEasy4jSchedule;"));
                assertTrue(application.contains("@EnableEasy4jSchedule"));
                String job = files.get("src/main/java/org/demo/job/HeartbeatJob.java");
                assertTrue(job.contains("import io.github.lbkones.schedule.Easy4jSchedule;"));
                assertTrue(job.contains("import io.github.lbkones.schedule.Easy4jTaskHandler;"));
                assertTrue(job.contains("import io.github.lbkones.schedule.ShardInfo;"));
                assertTrue(job.contains("import io.github.lbkones.schedule.handler.TaskContext;"));
                assertTrue(job.contains("import io.github.lbkones.schedule.history.JobLog;"));
                assertTrue(job.contains("@Easy4jSchedule("));
                assertFalse(job.contains("shardCount ="));
                assertTrue(job.contains("recordHeartbeat(ShardInfo.current(context))"));
                assertTrue(job.contains("@Easy4jTaskHandler(\"sample.heartbeat\")"));
                assertTrue(job.contains("heartbeat(TaskContext task)"));
                assertTrue(job.contains("recordHeartbeat(task.getShardInfo())"));
                assertTrue(job.contains("shard.shardIndex()"));
                assertTrue(job.contains("shard.shardCount()"));
                assertTrue(job.contains("JobLog.log("));
                assertTrue(files.get("README.md").contains("调整分片数"));
                var source = new ByteArrayResource(files.get("src/main/resources/application." + format)
                        .getBytes(StandardCharsets.UTF_8));
                var settings = "yaml".equals(format)
                        ? new YamlPropertySourceLoader().load("test", source).get(0)
                        : new PropertiesPropertySourceLoader().load("test", source).get(0);
                assertEquals("memory", settings.getProperty("spring.quartz.job-store-type"));
                assertEquals("true", String.valueOf(settings.getProperty("easy4j.disabled.db.autoddl")));
            }
        }
    }

    /**
     * 逐个选择 Spring Cloud 模块，验证网关列表结构、ORM 示例分层及代码正文的短类名。
     *
     * @throws Exception 读取模板或绑定配置失败
     */
    @Test
    void standardStarterAcceptsCloudModules() throws Exception {
        var generator = new ProjectGenerator(mapper);
        String starter = "ej-spring-boot-starter";
        String java = "src/main/java/org/demo/";
        for (String name : List.of("config-nacos", "registry-nacos", "openfeign", "seata",
                "pure-nacos", "gateway", "sentinel")) {
            String id = "ej-spring-cloud-" + name;
            var files = generator.render(new ProjectRequest(starter, "api", "org.demo", "demo", "1",
                    "org.demo", 8080, "yaml", List.of(id), List.of("crud", "noDdl")));
            assertTrue(files.get("pom.xml").contains("<artifactId>" + id + "</artifactId>"));
            assertTrue(files.get("pom.xml").contains("<artifactId>ej-bom-springboot</artifactId>"));
            for (String file : List.of("controller/req/NoteControllerReq", "dto/NoteDto", "domains/Note",
                    "service/INoteService", "service/impl/NoteServiceImpl", "mapstruct/MapperStruct",
                    "config/NoteOrmConfig", "mapper/NoteMapper")) {
                assertTrue(files.containsKey(java + file + ".java"), file);
            }
            files.forEach((path, source) -> {
                if (path.endsWith(".java")) {
                    source.lines().filter(line -> !line.startsWith("import ") && !line.startsWith("package "))
                            .forEach(line -> assertFalse(line.matches(".*(java|org|easy4j|io|com)\\.[a-z]+\\..*"), line));
                }
            });
            String yaml = files.get("src/main/resources/application.yaml");
            assertTrue(yaml.contains("easy4j:\n  server-name: demo\n  server-port: 8080"));
            assertFalse(yaml.contains("spring:\n  cloud:\n    nacos:"));
            assertTrue(yaml.contains("  disabled:\n    db:\n      autoddl: true"));
            /*
             * 标准 Starter 单独引入 Sentinel 时不含 Nacos 规则数据源。
             * 声明 datasource 会使 Spring 尝试创建缺少实现类的工厂。
             */
            if ("sentinel".equals(name)) {
                assertFalse(yaml.contains("datasource:"));
                assertTrue(files.get(java + "controller/NoteController.java").contains("@SentinelResource("));
            }
            assertEquals("gateway".equals(name), files.containsKey(java + "config/ReactiveI18nConfig.java"));
            if ("gateway".equals(name)) {
                assertTrue(yaml.contains("- id: upstream"));
                var source = new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8));
                var settings = new YamlPropertySourceLoader().load("test", source).get(0);
                assertEquals("Path=/proxy/**", settings.getProperty(
                        "spring.cloud.gateway.server.webflux.routes[0].predicates[0]"));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> generator.render(new ProjectRequest(starter, "api",
                "org.demo", "demo", "1", "org.demo", 8080, "yaml",
                List.of("ej-spring-cloud-config-nacos"), List.of("standaloneNacos"))));
    }

    /**
     * 服务端必须独立阻止路径越界、混用不同技术体系和请求注入另一个 Starter。
     *
     * @throws Exception 目录读取失败
     */
    @Test
    void rejectsUntrustedInputs() throws Exception {
        var generator = new ProjectGenerator(mapper);
        String starter = "ej-spring-nd-boot-starter";
        for (String value : List.of("../bad", "a/b", "a\\b", "con", "bad\r\n", "a</artifactId>")) {
            assertThrows(IllegalArgumentException.class, () -> generator.render(new ProjectRequest(starter, "api",
                    "org.demo", value, "1.0", "org.demo", 9000, "yaml", List.of(), List.of())));
        }
        for (String module : List.of("ej-seata-dubbo3", "sca-spring-boot-starter", "ej-initializr-spring-boot-starter")) {
            assertThrows(IllegalArgumentException.class, () -> generator.render(new ProjectRequest(starter, "api",
                    "org.demo", "demo", "1.0", "org.demo", 9000, "yaml", List.of(module), List.of())));
        }
        assertThrows(IllegalArgumentException.class, () -> generator.render(new ProjectRequest(starter, "api",
                "org.demo", "demo", "1.0", "org.class", 9000, "yaml", List.of(), List.of())));
        assertThrows(IllegalArgumentException.class, () -> generator.render(new ProjectRequest(starter, "provider",
                "org.demo", "demo", "1.0", "org.demo", 9000, "yaml", List.of(), List.of())));
    }
}
