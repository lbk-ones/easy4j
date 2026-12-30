package io.github.lbkones.initializr;

import tools.jackson.databind.ObjectMapper;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.io.IoUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 在应用启动时读取受信任的目录和模板，每次请求只在内存组装工程。
 * 发布包只使用类路径资源。直接运行框架模块时可读取本仓库的应用规则，
 * 不搜索宿主工作目录、不运行 Maven，也不解析宿主环境中的密码占位符。
 */
final class ProjectGenerator {

    private static final String ROOT = "easy4j-initializr/";
    private final Map<String, String> templates = MapUtil.newLinkedHashMap();
    private final Map<String, byte[]> guides = MapUtil.newLinkedHashMap();
    private final Map<String, String> guidePreview = MapUtil.newLinkedHashMap();
    final ProjectCatalog catalog;

    /**
     * 预加载全部模板，让缺失的资源或无效的引用在装配时就能发现。
     *
     * @param mapper 独立使用的 JSON 解析器
     * @throws IOException 目录、模板或应用规则无法读取
     * @throws IllegalStateException 目录组合无效、规则路径非法或必需的技能缺失
     */
    ProjectGenerator(ObjectMapper mapper) throws IOException {
        try (var input = new ClassPathResource(ROOT + "catalog.json").getInputStream()) {
            catalog = mapper.readValue(input, ProjectCatalog.class);
        }
        var names = SetUtil.newLinkedHashSet("pom.xml", "cloud-bom.xml", "AppApplication.java",
                "README.md", "gitignore");
        for (var entry : catalog.starters.entrySet()) {
            var starter = entry.getValue();
            if ("ej-initializr-spring-boot-starter".equals(entry.getKey()) || starter.templates.size() < 2
                    || !catalog.modules.keySet().containsAll(starter.modules)
                    || !catalog.features.keySet().containsAll(starter.features)
                    || starter.modules.stream().anyMatch(id -> id.endsWith("-starter") || starter.includes.contains(id))) {
                throw new IllegalStateException("项目初始化目录配置错误，检查 " + entry.getKey());
            }
            names.addAll(starter.files.values());
            for (var template : starter.templates.values()) {
                if (!starter.features.containsAll(template.selected)) {
                    throw new IllegalStateException("模板预选功能不可用，检查 " + template.label);
                }
                names.addAll(template.files.values());
            }
        }
        catalog.modules.values().forEach(module -> names.addAll(module.files.values()));
        for (var feature : catalog.features.values()) {
            names.addAll(feature.files.values());
            feature.variants.values().forEach(variant -> names.addAll(variant.files.values()));
        }
        for (String name : names) {
            try (var input = new ClassPathResource(ROOT + "templates/" + name + ".tpl").getInputStream()) {
                templates.put(name, IoUtil.readUtf8(input));
            }
        }
        var archive = new ClassPathResource(ROOT + "application-guides.zip");
        if (archive.exists()) {
            /*
             * Maven 构建冻结了规则。已有归档损坏时保留异常，不能用开发目录掩盖发布错误。
             */
            try (var zip = new ZipInputStream(archive.getInputStream(), StandardCharsets.UTF_8)) {
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    addGuide(entry.getName(), zip.readAllBytes());
                }
            }
        } else {
            loadDevelopmentGuides();
        }
        if (!guides.containsKey("AGENTS.md") || !guides.containsKey(".agents/skills/easy4j/SKILL.md")) {
            throw new IllegalStateException("初始化器未包含应用规则或 Easy4j Skill");
        }
    }

    /**
     * IDE 直接编译不会执行 Maven 的归档任务。仅允许从本模块的编译输出定位框架仓库，
     * 按构建时的映射读取应用约定和技能，目录流在启动阶段关闭。
     *
     * @throws IOException 缺少构建归档且无法确认开发目录，或规则文件不可读
     * @throws IllegalStateException 技能路径不能安全写入生成的工程
     */
    private void loadDevelopmentGuides() throws IOException {
        var source = ProjectGenerator.class.getProtectionDomain().getCodeSource();
        var location = source == null ? null : source.getLocation();
        Path classes = location != null && "file".equals(location.getProtocol())
                ? Path.of(URI.create(location.toExternalForm())).toRealPath() : null;
        if (classes == null || !classes.endsWith("ej-modules/ej-initializr/target/classes")) {
            throw new FileNotFoundException("缺少 " + ROOT + "application-guides.zip，请重新构建 ej-initializr");
        }
        /*
         * 固定从初始化器模块回到仓库根目录，不能使用启动进程的工作目录。
         * 应用约定与框架自身的 AGENTS.md 不同，目录和文件均不得借链接越出仓库。
         */
        Path module = classes.getParent().getParent();
        Path root = module.getParent().getParent();
        Path rules = root.resolve("docs/ai/application-agents.md");
        Path skills = root.resolve(".agents/skills");
        if (!Files.isRegularFile(module.resolve("pom.xml"))
                || !rules.equals(rules.toRealPath()) || !skills.equals(skills.toRealPath())) {
            throw new FileNotFoundException("无法定位 ej-initializr 对应的应用规则，请执行 Maven process-resources");
        }
        addGuide("AGENTS.md", Files.readAllBytes(rules));
        try (var files = Files.find(skills, Integer.MAX_VALUE, (path, attrs) -> attrs.isRegularFile())) {
            for (Path file : files.sorted().toList()) {
                if (file.equals(file.toRealPath())) {
                    addGuide(root.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
                }
            }
        }
    }

    /**
     * 预览保留规则中的占位符，下载保留原始字节，两种来源使用相同的路径校验。
     *
     * @param path 生成工程内的相对路径
     * @param bytes 由生成器持有的原始内容
     * @throws IllegalStateException 规则路径不在允许的范围内
     */
    private void addGuide(String path, byte[] bytes) {
        if ((!path.equals("AGENTS.md") && !path.startsWith(".agents/"))
                || path.contains("../") || path.contains("\\") || path.contains(":")) {
            throw new IllegalStateException("应用规则文件路径无效 " + path);
        }
        guides.put(path, bytes);
        guidePreview.put(path, new String(bytes, StandardCharsets.UTF_8));
    }

    /**
     * 合并 Starter、模板和可选功能。按模板声明数据库驱动，仅在使用 Cloud 组件时生成依赖管理。
     * 预览与下载均调用此方法，目录条目用末尾斜线标记。启用身份服务时为示例请求附带会话认证。
     *
     * @param request 一个项目的完整选项
     * @return 以项目根目录为基准的相对路径及 UTF-8 文本
     * @throws IllegalArgumentException 请求不符合目录约束
     */
    Map<String, String> render(ProjectRequest request) {
        var starter = request.validate(catalog);
        var template = starter.templates.get(request.template());
        var layers = ListTs.<ProjectCatalog.Option>mutableListOf(starter, template);
        var dependencies = SetUtil.newLinkedHashSet(request.starter());
        starter.modules.stream().filter(request.modules()::contains).forEach(dependencies::add);
        /*
         * 功能自动引入的模块也必须参与兼容校验和默认配置。先合并模块，再应用功能，
         * 使显式启用配置订阅等操作能够覆盖单独添加模块时的本地开发默认值。
         */
        var features = ListTs.<ProjectCatalog.Option>mutableListOf();
        for (String id : starter.features) {
            if (request.features().contains(id)) {
                var feature = catalog.features.get(id);
                features.add(feature);
                var variant = feature.variants.get(starter.variant);
                if (variant != null) {
                    features.add(variant);
                }
            }
        }
        features.forEach(feature -> dependencies.addAll(feature.dependencies));
        for (String id : starter.modules) {
            if (dependencies.contains(id)) {
                var module = catalog.modules.get(id);
                for (String conflict : module.conflicts) {
                    if (dependencies.contains(conflict)) {
                        throw new IllegalArgumentException(id + " 与 " + conflict + " 不能同时使用");
                    }
                }
                layers.add(module);
            }
        }
        layers.addAll(features);
        Map<String, String> config = MapUtil.newLinkedHashMap();
        config.put("easy4j.server-name", request.artifact());
        config.put("easy4j.server-port", String.valueOf(request.port()));
        var annotationTypes = SetUtil.newLinkedHashSet(starter.applicationAnnotation);
        var notes = new StringBuilder();
        Map<String, String> files = MapUtil.newLinkedHashMap();
        files.put("pom.xml", "pom.xml");
        files.put("README.md", "README.md");
        files.put(".gitignore", "gitignore");
        files.put("{{java}}/AppApplication.java", "AppApplication.java");
        for (var layer : layers) {
            dependencies.addAll(layer.dependencies);
            config.putAll(layer.config);
            files.putAll(layer.files);
            if (StrUtil.isNotBlank(layer.annotation)) {
                annotationTypes.add(layer.annotation);
            }
            if (StrUtil.isNotBlank(layer.note)) {
                notes.append("- ").append(layer.label).append(" · ").append(layer.note).append('\n');
            }
        }
        /*
         * H2 示例默认由 Spring Boot 发现 schema.sql。选择 Flyway 后只保留迁移，
         * 避免同一脚本被两套初始化机制重复执行。
         */
        if (request.features().contains("flyway") && "init.sql".equals(files.get("src/main/resources/schema.sql"))) {
            files.remove("src/main/resources/schema.sql");
        }
        dependencies.removeAll(starter.includes);
        /*
         * 网关、文档聚合和独立监控没有业务主库。选装合并后的日志模块时保留 Logback，
         * 排除依赖主库的 ORM 与日志后台任务。WebFlux 继续使用网关的国际化配置。
         */
        if (dependencies.contains("ej-log") && "memory".equals(starter.variant)) {
            String key = "spring.autoconfigure.exclude";
            var excluded = SetUtil.newLinkedHashSet(StrUtil.splitLiteralToList(config.get(key), SP.COMMA));
            excluded.add("io.github.lbkones.dbaccess.Config");
            excluded.add("io.github.lbkones.log.Config");
            if ("reactive".equals(config.get("spring.main.web-application-type"))) {
                excluded.add("io.github.lbkones.webmvc.Config");
            }
            config.put(key, String.join(SP.COMMA, excluded));
        }
        var pom = new StringBuilder();
        for (String dependency : dependencies) {
            /*
             * 目录中的 Easy4j 模块使用同一版本，第三方驱动的版本由 Spring Boot 父 POM 管理。
             */
            int split = dependency.indexOf(':');
            String group = split < 0 ? "io.github.lbk-ones" : dependency.substring(0, split);
            pom.append("        <dependency>\n")
                    .append("            <groupId>").append(group).append("</groupId>\n")
                    .append("            <artifactId>").append(dependency.substring(split + 1)).append("</artifactId>\n");
            if (split < 0) {
                pom.append("            <version>${easy4j.version}</version>\n");
            }
            pom.append("        </dependency>\n");
        }

        String packagePath = request.packageName().replace('.', '/');
        String java = "src/main/java/" + packagePath;
        Map<String, String> values = MapUtil.newLinkedHashMap();
        values.put("{{notes}}", notes.toString().stripTrailing());
        values.put("{{group}}", request.group());
        values.put("{{artifact}}", request.artifact());
        values.put("{{version}}", request.version());
        values.put("{{package}}", request.packageName());
        values.put("{{java}}", java);
        values.put("{{starter}}", request.starter());
        values.put("{{template}}", template.label);
        values.put("{{port}}", String.valueOf(request.port()));
        values.put("{{format}}", request.format());
        values.put("{{easy4j}}", catalog.version);
        values.put("{{boot}}", catalog.boot);
        var imports = new StringBuilder();
        var annotations = new StringBuilder();
        for (String type : annotationTypes) {
            imports.append("import ").append(type).append(";\n");
            annotations.append('@').append(type.substring(type.lastIndexOf('.') + 1)).append('\n');
        }
        values.put("{{imports}}", imports.toString());
        values.put("{{annotations}}", annotations.toString());
        /*
         * 独立工程不会继承 Starter 的依赖管理。按内置模块和最终选装模块判断是否需要
         * Easy4j BOM，统一 Spring Cloud 与 Alibaba 的传递依赖，避免旧版 Cloud Commons 拒绝 Boot 4.2。
         */
        boolean usesCloud = Stream.concat(starter.includes.stream(), dependencies.stream())
                .anyMatch(id -> id.startsWith("ej-spring-cloud-"));
        values.put("{{cloudBom}}", usesCloud ? "\n\n" + templates.get("cloud-bom.xml").stripTrailing() : "");
        values.put("{{dependencies}}", pom.toString().stripTrailing());
        if (request.features().contains("crud")) {
            bindCrud(values, starter, dependencies, config, request.packageName());
            /*
             * 身份服务会保护生成的笔记接口。示例从私有 HTTP 环境读取凭据，只在本次客户端会话使用令牌。
             * 保留未启用认证时的请求格式，不在业务控制器上添加匿名访问例外。
             */
            boolean login = request.features().contains("sauthAdmin");
            values.put("{{loginStep}}", login ? """
                    ### 先在控制台创建租户和用户，将 tenantId、username、password 配置到 HTTP 客户端的私有环境中
                    POST http://localhost:%d/sauth/login
                    Content-Type: application/json

                    {"tenantId":{{tenantId}},"username":"{{username}}","password":"{{password}}"}

                    > {%%
                        client.assert(response.body.code === "0", "登录失败，请核对租户与账号");
                        client.global.set("noteToken", response.body.data.token);
                    %%}

                    """.formatted(request.port()) : "");
            values.put("{{noteAuthHeader}}", login ? "\nX-Access-Token: {{noteToken}}" : "");
        }

        Map<String, String> result = MapUtil.newLinkedHashMap();
        for (String directory : ListTs.mutableListOf("auth", "config", "controller/req", "domains", "dto", "enums",
                "mapper", "mapstruct", "service/impl", "feign/req", "feign/fallback", "utils")) {
            result.put(java + "/" + directory + "/", "");
            result.put("src/test/java/" + packagePath + "/" + directory + "/", "");
        }
        result.put("src/main/resources/db/migration/", "");
        result.put("src/main/resources/i18n/", "");
        result.put("src/main/resources/META-INF/services/", "");
        files.forEach((path, name) -> {
            String target = expand(path, values);
            if (target.startsWith("/") || target.contains("..") || target.contains("\\") || target.contains(":")) {
                throw new IllegalStateException("初始化模板的输出路径必须位于工程内");
            }
            result.put(target, expand(templates.get(name), values));
        });

        config.replaceAll((key, value) -> expand(value, values));
        result.put("src/main/resources/application." + request.format(), ProjectSettings.render(config, request.format()));
        result.putAll(guidePreview);
        return result;
    }

    /**
     * 根据实际依赖为 CRUD 模板选择写操作注解、限流资源和分页类型。
     * 轻量应用保留通用模块，只有启用 Redis 后才能使用写请求幂等。
     *
     * @param values 当前请求的模板变量，原地填充示例所需的导入与声明
     * @param starter 提供内置组件清单和存储方案的启动器
     * @param dependencies 最终写入项目的依赖
     * @param config 合并后的配置，用于识别显式关闭的 Sentinel
     * @param packageName 应用根包名
     */
    private void bindCrud(Map<String, String> values, ProjectCatalog.Starter starter,
                          Set<String> dependencies, Map<String, String> config, String packageName) {
        var available = SetUtil.newLinkedHashSet(starter.includes);
        available.addAll(dependencies);
        var controllerImports = new StringBuilder();
        var write = new StringBuilder();
        boolean jdbc = "jdbc".equals(starter.variant);
        boolean redis = "true".equals(config.get("easy4j.redis-enable"));
        if (available.contains("ej-idempotent") && (jdbc || redis)) {
            controllerImports.append("import io.github.lbkones.idempotent.WebIdempotent;\n");
            write.append("@WebIdempotent\n    ");
        }
        if (available.contains("ej-log") && jdbc) {
            controllerImports.append("import io.github.lbkones.log.RequestLog;\n");
            write.append("@RequestLog\n    ");
        }
        boolean sentinel = available.contains("ej-spring-cloud-sentinel")
                && !"false".equals(config.get("spring.cloud.sentinel.enabled"));
        if (sentinel) {
            controllerImports.append("import com.alibaba.csp.sentinel.annotation.SentinelResource;\n");
        }
        for (String action : ListTs.mutableListOf("createNote", "updateNote", "deleteNote", "getNote", "pageNotes")) {
            values.put("{{" + action + "}}", sentinel ? "@SentinelResource(\"" + action + "\")\n    " : "");
        }
        String pageImport = jdbc ? "import io.github.lbkones.dbaccess.domain.PageRes;\n" : "import java.util.List;\n";
        values.put("{{controllerImports}}", controllerImports.append(pageImport).toString());
        values.put("{{write}}", write.toString());
        values.put("{{serviceImports}}", pageImport + (jdbc
                ? "import " + packageName + ".domains.Note;\nimport io.github.lbkones.dbaccess.orm.base.IService;\n"
                : ""));
        values.put("{{extendsService}}", jdbc ? " extends IService<Note>" : "");
        values.put("{{pageType}}", jdbc ? "PageRes" : "List<NoteDto>");
    }

    /**
     * 仅替换内置占位符，保留 Maven 和 Spring 使用的美元符号表达式。
     *
     * @param text 模板内容或输出路径
     * @param values 本次工程的替换值
     * @return 替换后的文本
     */
    private String expand(String text, Map<String, String> values) {
        for (var value : values.entrySet()) {
            text = text.replace(value.getKey(), value.getValue());
        }
        return text;
    }

    /**
     * 统一写入工程根目录，先完成压缩再提交响应，防止异常时下载残缺文件。
     *
     * @param artifact 已校验的项目名
     * @param files 本次渲染完成的文件和空目录
     * @return 可直接下载的压缩包
     * @throws IOException 压缩流写入失败
     */
    byte[] zip(String artifact, Map<String, String> files) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (var file : files.entrySet()) {
                var entry = new ZipEntry(artifact + "/" + file.getKey());
                entry.setTime(0);
                zip.putNextEntry(entry);
                byte[] guide = guides.get(file.getKey());
                zip.write(guide == null ? file.getValue().getBytes(StandardCharsets.UTF_8) : guide);
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
