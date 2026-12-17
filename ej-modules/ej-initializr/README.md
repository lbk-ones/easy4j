# Easy4j 项目初始化器

使用浏览器生成 Java 17、Maven、Spring Boot 4.2.0 和 Easy4j 2.1.7 工程。支持在控制台新标签页使用，也可运行[独立 Starter](../../ej-starter/ej-initializr-spring-boot-starter/README.md)。页面资源、目录和模板全部在 JAR 内，无需挂载 Easy4j 源码或安装 Node.js。

9 个 Starter 中，独立初始化器提供生成服务，另 8 个应用入口共 17 套模板。每套可生成 YAML 和 Properties。生成包的 README 链接到随包提供的 [Spring Boot 4 升级与回退指南](../../.agents/skills/easy4j/references/boot4.md)。当前源码与旧基线共用 2.1.7，构建应用时请指定同一批 Boot 4 构件所在的独立 Maven 仓库。

完整验证可从仓库根目录运行 [phase6.ps1](../../docs/boot42/phase6.ps1)，它启动已安装的初始化器，下载所有模板并检查应用包。再将输出的工程目录分别传给 [start-generated.ps1](../../docs/boot42/start-generated.ps1) 和 [monitor.ps1](../../docs/boot42/monitor.ps1) 的 `-Work` 参数。前者使用临时 Nacos 和下游服务，后者使用临时 PostgreSQL 和 MySQL。

## 嵌入已有应用

在已启用 [ej-console](../ej-console/README.md) 的 Servlet 应用里加入下列模块。已导入同版本 Easy4j BOM 的应用可省略版本。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-initializr</artifactId>
    <version>2.1.7</version>
</dependency>
```

沿用当前应用的控制台配置。以下两种格式任选其一。

```properties
easy4j.console.enabled=true
easy4j.console.username=admin
easy4j.console.password=${CONSOLE_PASSWORD}
```

```yaml
easy4j:
  console:
    enabled: true
    username: admin
    password: "${CONSOLE_PASSWORD}"
```

从 `/e4j/console/index.html` 的「初始化项目」卡片打开 `/e4j/initializr/index.html`。两处路径都保留应用上下文。模块仅在控制台开关为真时注册，页面、目录、预览和下载均使用控制台的 Basic 认证。不要向公网直接暴露管理入口。仓库内的 [ej-console-example](../../ej-texample/ej-console-example/pom.xml) 已引入此模块。

## 日志模块

标准、轻量、JPA、Dubbo 3 和 SCA 应用已包含 `ej-log`。网关、文档聚合和独立监控可以选装该模块，生成器会保留原有的无主库配置，跳过 ORM 和数据库日志自动装配。WebFlux 网关同时跳过 MVC 配置。应用日志默认输出文本，需要容器标准输出或滚动 JSON 文件时可复制 [Logback 的 Properties 或 YAML 模板](../ej-log/README.md#logback-应用日志)。

## 选择工程

1. 选择一个 Starter，再选配套模板。初始化器自己的 Starter 不参与选择。
2. 按需切换功能。功能会自动添加所需依赖、配置、启动注解和示例文件。附加模块可同时提供本地启动配置、注解和文件。已包含或由功能自动引入的构件不会重复写入 POM。
3. 填写 Group ID、Artifact ID、版本、根包和端口，选择 YAML 或 Properties。手动编辑根包后，修改工程名会保留自定义包名。
4. 预览最终文件，下载 ZIP 并解压。在包含 `pom.xml` 的目录运行 `mvn clean package`，按生成的 README 启动。需要能解析对应版本的 Easy4j 构件。若在开发未发布的版本，先在框架仓库执行 `mvn install -DskipTests`。

| Starter | 配套模板 |
| --- | --- |
| `ej-spring-boot-starter` | REST 服务、基础工程、开发工作台 |
| `ej-spring-nd-boot-starter` | 轻量骨架、内存 API |
| `jpa-spring-boot-starter` | 本地开发、脚本迁移 |
| `dubbo3-spring-boot-starter` | 本地提供者、Nacos 提供者 |
| `sca-spring-boot-starter` | 本地调试、注册发现 |
| `sca-gateway-spring-boot-starter` | HTTP 转发、服务发现路由 |
| `knife4j-nacos-aggregation-starter` | 单服务文档、多服务文档 |
| `ej-rpc-monitor-spring-boot-starter` | PostgreSQL、MySQL |

- 每个工程根目录包含 `.agents/` 和 `AGENTS.md`。后者来自[应用编码约定](../../docs/ai/application-agents.md)，技能和规则按原始文件内容复制，预览和 ZIP 中均可查看。
- 工程继承 `spring-boot-starter-parent`，直接声明 Easy4j 依赖版本。编译插件配置 Lombok、`lombok-mapstruct-binding`、MapStruct 处理器和 Spring Boot 配置处理器。生成的转换器位于 `target/generated-sources/annotations`。
- SCA、网关和选装 `ej-spring-cloud-*` 模块的工程还会导入同版本的 `ej-bom-springboot`，统一管理 Spring Cloud 2026.0.0 与 Alibaba 2025.1.0.0 的传递依赖。升级已有工程时请同步导入该 BOM，保留 Spring Cloud 兼容性校验。
- 已有工程升级至 Spring Boot 4.2.0 后可移除 `commons-lang3.version` 的 3.18.0 覆盖，直接使用父 POM 管理的 3.21.0。网关、文档聚合和独立监控如配置了 `spring.autoconfigure.exclude`，请将数据源排除项改为 `org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`。
- 启动入口为根包的 `AppApplication`。笔记示例按 `controller/req`、`domains`、`dto`、`mapstruct`、`service/impl` 分层，持久化示例另有 `config/NoteOrmConfig` 和 `mapper/NoteMapper`。按 `requests.http` 测试新增、修改、详情、分页和删除。
- 标准、Dubbo 3、JPA 和 SCA 工程使用 H2 开发数据源。勾选 CRUD 后，Spring SQL 初始化会对嵌入式库执行 `schema.sql`，创建示例业务表 `sample_note`。`easy4j.disabled.db.autoddl` 控制框架建表。需要关闭业务脚本时设置 `spring.sql.init.mode=never`，选择 Flyway 时改由 `db/migration/h2/V1__init.sql` 管理表结构，项目不再生成 `schema.sql`。轻量、独立网关、文档聚合与监控模板使用进程内存保存笔记，重启清空。
- Dubbo 3 提供者生成 Echo 接口与实现。SCA 与 Dubbo 的服务治理依赖分别维护。SCA 本地模板保留启动期校验需要的 Nacos 地址和 Data ID，关闭远程订阅、服务注册及 Sentinel 自动装配。网关由 Easy4j 注册 Sentinel 过滤器，排除重复的原生网关装配。
- 注册发现、文档聚合需提供可用的 Nacos。独立 RPC 监控使用 `MONITOR_DB_URL` 连接已有指标库，还需设置 `CONSOLE_PASSWORD`。选择 Redis 等功能后按预览配置提供环境变量。生成过程不会读取宿主应用的凭据。
- Dubbo 3、JPA、SCA 应用已内置标准 Starter 的通用模块。勾选控制台、加密、Redis 等功能会生成对应的配置与注解，POM 省略已内置的依赖。勾选「Seata 事务」时，标准应用和 SCA 会显式引入 `ej-spring-cloud-seata`，Dubbo 3 引入 `ej-seata-dubbo3`。
- **Seata 事务**。勾选后生成工程显式引入 Cloud 或 Dubbo 3 事务模块，由模块传递引入 `ej-seata-boot`，为 Boot 4.2.0 适配 Seata 2.5.0。设置 `SEATA_TC` 指向可达的协调器。使用 AT 时在每个业务库预建 `undo_log`，显式设置 `seata.enable-auto-data-source-proxy=true` 和 `seata.client.undo.log-table=undo_log`。参见[双服务提交与回滚验证](../../docs/boot42/seata-at/README.md)。
- 标准、JPA、Dubbo 3、SCA 和轻量应用均经 `ej-schedule → ej-rpc → ej-registry` 引入调度、通信和注册模块，无需在 POM 重复添加。默认模板不会启用任务调度。
- 标准、JPA、Dubbo 3、SCA 可勾选「定时任务示例」。该选项添加 `org.quartz-scheduler:quartz` 和 `@EnableEasy4jSchedule`，生成 `job/HeartbeatJob.java`。示例使用内存调度，延时 5 秒后首次触发，之后每分钟触发一次，默认在本机执行一片。
- [轻量应用](../../ej-starter/ej-spring-nd-boot-starter/README.md)使用 `@Easy4JStarterNd`，不引入 `ej-datasource`、Spring JDBC 和 H2 驱动。已内置的模块仍受各自的运行条件限制，数据库相关功能请使用带主库的 Starter。

## 在控制台验证任务分片

1. 生成工程时勾选「定时任务示例」和「运维控制台」，取消「关闭内部建表」以启用执行历史。设置 `CONSOLE_PASSWORD` 后启动应用。
2. 打开「任务调度」的「任务定义」，找到 `HeartbeatJob_scheduleheartbeat`，点击「分片数」列将其改为 3。手动触发全部分片，或等待下一次定时触发。
3. 在「分片批次」中检查本中心最近一批的计划数和成功数均为 3。长任务可在这里停止后续派发，已受理的片继续收尾。批次统计无需数据库，重启后清空。
4. 在「执行历史」中选择「查看同批」，默认采样配置下应能看到编号 0、1、2 的三条流水。打开「明细与日志」查看各片的心跳。将分片数设回 1 即可恢复单次执行。示例使用内存调度，应用重启后也会恢复默认值。

大批量处理可参考[分片算法](../ej-schedule/docs/shard-algorithms.md)和[S3 全桶分片与断点续扫](../ej-schedule/docs/s3-scan.md)。初始化器生成的心跳任务保持单次执行，不会默认发起远程扫描。

本机入口通过 `ShardInfo.current(context)` 获取分片，具名处理器通过 `task.getShardInfo()` 获取同样的快照。接入真实业务时，可用 `shard.matches(id)` 按数值主键筛选本片数据，避免各片重复处理。启用远程分发前，按[任务调度指南](../../.agents/skills/job/SKILL.md)配置双方共用的 JDBC 注册库或 Nacos 注册中心，并在 Worker 上注册接收 `TaskContext` 的 `@Easy4jTaskHandler("sample.heartbeat")`。请使用包含分片 API 的对应版本构件。

## 生成的应用配置

YAML 与 Properties 优先使用 Easy4j 简写。项目名和端口写入 `easy4j.server-name`、`easy4j.server-port`，迁移和事务使用 `easy4j.flyway-enable`、`easy4j.seata-enable`。JPA、网关路由和自动装配排除项等没有对应简写时保留原生配置。

例如标准应用选择 Flyway、Spring Cloud 配置订阅和注册发现后，生成的核心配置如下。请使用包含两个 Nacos 开关的 `ej-base` 版本，开发快照需要重新构建。

```yaml
easy4j:
  server-name: demo-03
  server-port: 8080
  data-source-url: 'jdbc:h2:mem:demo@sa:'
  flyway-enable: true
  nacos-url: ${NACOS_ADDR:127.0.0.1:8848}
  data-ids: demo-03.yaml
  nacos-config-enable: true
  enable-sca: true
  nacos-discovery-enable: true
  force-register-to-registry: true
```

选择「接口文档」只补充缺少的 `ej-knife4j` 依赖，文档开关沿用模块默认值。标准、SCA 和 Dubbo 3 应用选择「Seata 事务」后，使用 `easy4j.seata-tc-url=${SEATA_TC:127.0.0.1:8091}` 直连实际事务组映射的集群，多个 TC 地址用逗号分隔。Dubbo 3 和 Spring Cloud 分别引入各自的事务模块。

## 标准应用选用 Spring Cloud

选择 `ej-spring-boot-starter` 后，在「附加模块」的 Spring Cloud 分组中可选以下组件。选择「功能」中的配置订阅、注册发现或 Seata 事务时，会自动带上对应模块并开启远程连接。

| 模块 | 用法 |
| --- | --- |
| `ej-spring-cloud-config-nacos` | 启用配置订阅后通过 `NACOS_ADDR` 读取与应用同名的 YAML |
| `ej-spring-cloud-registry-nacos` | 启用注册发现后通过 `NACOS_ADDR` 连接注册中心 |
| `ej-spring-cloud-openfeign` | 自动添加 `@EnableEasy4jOpenFeign` |
| `ej-spring-cloud-seata` | 启用事务后通过 `SEATA_TC` 指定 TC 地址 |
| `ej-spring-cloud-sentinel` | 为启用 Sentinel 的 CRUD 接口添加资源注解 |
| `ej-spring-cloud-gateway` | 切换到 WebFlux，排除 MVC 装配，`/proxy/**` 转发至 `UPSTREAM`。依赖 Servlet 的控制台需在其他服务中使用 |
| `ej-spring-cloud-pure-nacos` | 独立配置适配，生成 `@EnableNacosConfigCenter`，设置 `NACOS_ADDR` 和 `easy4j.nacos-config-enable=true` 后启用 |

独立 Nacos 适配与 SCA Nacos 等存在冲突的组合会在页面禁用，服务端也会校验。下载时选择 YAML 会输出缩进层级和路由列表，Properties 使用等价的点分键和列表下标。

## 维护模板和目录

构建 `ej-initializr` 时，Maven 在 `process-resources` 阶段从仓库根目录打包 `.agents/` 和 `docs/ai/application-agents.md`。更新规则或技能后重新构建初始化器并部署。运行时只读 JAR 内的资源，不会复制宿主应用的规则或本地文件。

编辑 [catalog.json](src/main/resources/easy4j-initializr/catalog.json) 和 [templates](src/main/resources/easy4j-initializr/templates)。也可以在应用的 `src/main/resources/easy4j-initializr/` 下用相同路径放置自定义目录和模板，应用资源需优先于依赖 JAR。目录采用整体替换，变更后重启。仅由受信任的维护者提供这些文件，它们会写入使用者将要执行的工程。

| 字段 | 作用 |
| --- | --- |
| `version`、`boot` | Easy4j 构件版本与 Spring Boot 父 POM 版本 |
| `starters` | 以 Starter 构件名为键，每项至少有两个 `templates`。`includes` 声明已有构件，`modules` 和 `features` 限制额外选项，`applicationAnnotation` 可替换默认入口注解 `Easy4JStarter` |
| `modules` | 以 Easy4j 模块构件名为键，`name` 和 `group` 用于展示与搜索，`conflicts` 列出互斥模块 |
| `features` | 定义功能名称、说明和生成规则。模板的 `selected` 为预选功能，允许用户取消。按 Starter 的 `variant` 选择 `variants` 中的 `jdbc` 或 `memory` 示例 |
| `dependencies` | Easy4j 构件名，或由 Spring Boot 父 POM 管理版本的 `groupId:artifactId` |
| `config` | 字符串键值，依次合并 Starter、模板、模块和功能，后者覆盖同名键 |
| `annotation`、`files` | 启动注解全限定名（生成代码自动拆成 import 和短类名），以及从工程内相对路径到模板名的映射。模板名自动附加 `.tpl` |

例如为某个已有 Starter 的 `templates` 增加以下项。`crud` 和 `docs` 必须同时在该 Starter 的 `features` 范围内。

```json
{
  "team": {
    "label": "团队接口",
    "note": "默认带笔记示例和接口文档。",
    "selected": ["crud", "docs"],
    "config": {"easy4j.server-name": "{{artifact}}"},
    "files": {"docs/guide.md": "guide.md"}
  }
}
```

新建 `templates/guide.md.tpl` 即可提供示例文档。`{{java}}` 表示带根包的主源码目录，`{{package}}` 为 Java 包名，`{{artifact}}` 为工程名，`{{port}}` 为端口。其他变量见 [ProjectGenerator](src/main/java/easy4j/infra/initializr/ProjectGenerator.java)。Spring 与 Maven 的 `${...}` 不会在生成时求值。

## 验证

在仓库根目录运行以下命令，覆盖全部模板的两种配置格式、依赖去重、路径和组合校验、真实 Servlet 容器与控制台认证。

```text
mvn -pl :ej-initializr-spring-boot-starter,:ej-console -am package "-Dtest=ProjectGeneratorTest,InitializrApplicationTest,ConsoleServletTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

变更 Starter 版本或业务模板时，再解压对应项目运行 Maven 并启动检查。文件生成测试本身不会执行生成的项目。
