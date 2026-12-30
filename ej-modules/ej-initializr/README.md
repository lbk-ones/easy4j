# Easy4j 项目初始化器

生成 Java 17、Spring Boot 4.2.0、Easy4j 3.0.5 的 Maven 工程。可嵌入控制台或运行[独立 Starter](../../ej-starter/ej-initializr-spring-boot-starter/README.md)，页面与模板内置，无需 Node.js。

构建和生成工程使用同一批 Boot 4 构件，Maven 仓库与旧版隔离。[升级与回退](../../.agents/skills/easy4j/references/boot4.md)

- 标准、轻量、JPA、Dubbo 3 和 SCA 工程可选[文件存储](../ej-storage/README.md)。`modules` 选择 `ej-storage` 后默认使用工作目录的 `.easy4j-storage`。轻量工程无主库，支持对象操作。
- 上述带主库的四种工程还可选「身份管理与单点登录」（`features` 的 `sauthAdmin`），包含控制台和[登录页](../ej-sauth/OAUTH2.md)。启动前设置 `CONSOLE_PASSWORD`、`SAUTH_JWT_SECRET`。H2 使用 HikariCP 建表，已有表可重新选择 `noDdl`。应用图标需另选文件存储。可在[用户池](../ej-sauth-admin/README.md#用户池管理)预置账号，按需配置[登录策略](../ej-sauth/LOGIN.md)和[登录页外观](../ej-sauth/PORTAL.md)。带主库的控制台还可[管理托管文件](../ej-console/README.md#文件存储管理)。

## 嵌入已有应用

在使用 [ej-console](../ej-console/README.md) 的 Servlet 应用中添加依赖。已导入同版本 BOM 时可省略版本。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-initializr</artifactId>
    <version>3.0.5</version>
</dependency>
```

已有控制台配置可复用。

```properties
easy4j.console.enabled=true
easy4j.console.username=admin
easy4j.console.password=${CONSOLE_PASSWORD}
```

从 `/e4j/console/index.html` 的「初始化项目」打开 `/e4j/initializr/index.html`。路径保留上下文。仅开启控制台后注册，页面和接口共用 Basic 认证，禁止直接暴露到公网。[示例](../../ej-texample/ej-console-example/pom.xml)

## 选择工程

1. 选 Starter、模板和功能。生成器按需添加依赖、注解、配置和文件，自动去重。
2. 填写 Group ID、Artifact ID、版本、根包和端口，选择 YAML 或 Properties。自定义根包不随工程名变化。
3. 预览、下载并解压，在 `pom.xml` 所在目录运行 `mvn clean package`，按 README 启动。未发布的构件需先在框架仓库用同一隔离仓库执行 `mvn install -DskipTests`。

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

### 工程内容

- 入口为根包的 `AppApplication`。按 `requests.http` 验证笔记增删改查和分页。持久化示例含 `config/NoteOrmConfig` 与 `mapper/NoteMapper`。MapStruct 输出在 `target/generated-sources/annotations`。
- ZIP 内含 `.agents/` 和由[应用约定](../../docs/ai/application-agents.md)生成的 `AGENTS.md`。凭据从环境变量提供，不读取宿主凭据。
- POM 继承 `spring-boot-starter-parent`，配置 Lombok、MapStruct 与 Boot 注解处理器。仅使用 Cloud 组件时导入 `ej-bom-springboot`（Cloud 2026.0.0、Alibaba 2025.1.0.0），保留兼容性校验。模板按所选数据库显式声明 JDBC 驱动，换库或使用 Excel 时按[依赖说明](../../.agents/skills/easy4j/references/boot4.md#精简-spring-boot-4-应用的运行依赖)调整。
- Boot 4.2.0 可移除 Commons Lang 3.18.0 覆盖，使用父 POM 的 3.21.0。排除数据源自动配置时使用 `org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`。

### 按场景准备依赖

| 场景 | 启动前检查 |
| --- | --- |
| 标准、JPA、Dubbo 3、SCA | 默认 H2。CRUD 由 `schema.sql` 建 `sample_note`，用 `spring.sql.init.mode=never` 停用。勾选 Flyway 后改用 `db/migration/h2/V1__init.sql`。`easy4j.disabled.db.autoddl` 只管框架表 |
| [轻量应用](../../ej-starter/ej-spring-nd-boot-starter/README.md) | `@Easy4JStarterNd` 不引入主库、Spring JDBC 或 H2。轻量、网关、聚合、监控的内存示例重启后清空 |
| 服务治理 | Dubbo 提供者含 Echo 实现。SCA 本地模板保留 Nacos 地址与 Data ID 供校验，关闭订阅、注册和 Sentinel。网关由 Easy4j 注册 Sentinel 过滤器 |
| 注册、聚合与监控 | 注册发现和文档聚合需要 Nacos。独立监控需 `MONITOR_DB_URL` 和 `CONSOLE_PASSWORD`。接口文档沿用 `ej-knife4j` 默认开关 |
| Seata 2.5.0 | 标准和 SCA 引入 `ej-spring-cloud-seata`，Dubbo 引入 `ej-seata-dubbo3`，均传递引入 `ej-seata-boot`。`SEATA_TC` 指向协调器，多地址用逗号分隔 |

AT 模式在每个业务库预建 `undo_log`，设置 `seata.enable-auto-data-source-proxy=true` 和 `seata.client.undo.log-table=undo_log`。[双服务提交与回滚](../../docs/boot42/seata-at/README.md)

## 日志模块

标准、轻量、JPA、Dubbo 3 和 SCA 内置 `ej-log`。网关、聚合和监控可选装，仍跳过 ORM 和数据库日志，WebFlux 网关另跳过 MVC。默认文本输出，见 [Logback 配置](../ej-log/README.md#logback-应用日志)。

## 在控制台验证任务分片

标准、JPA、Dubbo 3、SCA 和轻量均通过 `ej-schedule → ej-rpc → ej-registry` 引入调度相关模块，默认不开启。前四种可生成内存调度示例，自动添加 Quartz、`@EnableEasy4jSchedule` 和 `job/HeartbeatJob.java`。5 秒后首次触发，此后每分钟执行一片。

1. 勾选「定时任务示例」「运维控制台」，取消「关闭内部建表」以记录历史。设置 `CONSOLE_PASSWORD` 并启动。
2. 在「任务调度 → 任务定义」把 `HeartbeatJob_scheduleheartbeat` 的分片数改为 3，触发全部分片。
3. 在「分片批次」核对计划和成功均为 3。停止派发不影响已受理的片，批次统计重启清空。
4. 在「执行历史 → 查看同批」核对 0、1、2 的流水和心跳。改回 1 或重启恢复。

本机用 `ShardInfo.current(context)`，具名处理器用 `task.getShardInfo()`。按 `shard.matches(id)` 筛选，避免重复。远程分发需共享 JDBC 或 Nacos 注册中心，Worker 注册接收 `TaskContext` 的 `@Easy4jTaskHandler("sample.heartbeat")`。见[任务调度](../../.agents/skills/job/SKILL.md)、[分片算法](../ej-schedule/docs/shard-algorithms.md)和 [S3 续扫](../ej-schedule/docs/s3-scan.md)。

## 生成的应用配置

优先使用 Easy4j 简写，JPA、路由和自动装配排除项保留原生键。标准应用选用 Flyway、配置订阅和注册发现时，确认 `ej-base` 支持以下 Nacos 开关。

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

Seata 直连地址使用 `easy4j.seata-tc-url=${SEATA_TC:127.0.0.1:8091}`。

## 标准应用选用 Spring Cloud

在「附加模块 → Spring Cloud」按需选择。勾选订阅、注册发现或事务功能时，自动添加对应模块并启用连接。

| 模块 | 用法 |
| --- | --- |
| `ej-spring-cloud-config-nacos` | 启用配置订阅后通过 `NACOS_ADDR` 读取与应用同名的 YAML |
| `ej-spring-cloud-registry-nacos` | 启用注册发现后通过 `NACOS_ADDR` 连接注册中心 |
| `ej-spring-cloud-openfeign` | 自动添加 `@EnableEasy4jOpenFeign` |
| `ej-spring-cloud-seata` | 启用事务后通过 `SEATA_TC` 指定 TC 地址 |
| `ej-spring-cloud-sentinel` | 为启用 Sentinel 的 CRUD 接口添加资源注解 |
| `ej-spring-cloud-gateway` | 切换到 WebFlux，排除 MVC 装配，`/proxy/**` 转发至 `UPSTREAM`。依赖 Servlet 的控制台需在其他服务中使用 |
| `ej-spring-cloud-pure-nacos` | 独立配置适配，生成 `@EnableNacosConfigCenter`，设置 `NACOS_ADDR` 和 `easy4j.nacos-config-enable=true` 后启用 |

独立 Nacos 和 SCA Nacos 等互斥组合由页面与服务端共同校验。

## 维护模板和目录

修改 [catalog.json](src/main/resources/easy4j-initializr/catalog.json) 和 [templates](src/main/resources/easy4j-initializr/templates)。宿主可用同路径资源覆盖，目录整体替换，重启生效。只接受可信模板。

Maven 在 `process-resources` 阶段生成 `application-guides.zip`。IDEA 直接运行本仓库的 `ej-initializr/target/classes` 时，若缺少归档，初始化器会读取仓库的 `docs/ai/application-agents.md` 和 `.agents/skills/`。发布包始终使用内置归档，更新规则后需重新构建。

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

新建 `templates/guide.md.tpl` 即可提供示例文档。`{{java}}` 表示带根包的主源码目录，`{{package}}` 为 Java 包名，`{{artifact}}` 为工程名，`{{port}}` 为端口。其他变量见 [ProjectGenerator](src/main/java/io/github/lbkones/initializr/ProjectGenerator.java)。Spring 与 Maven 的 `${...}` 不会在生成时求值。

## 验证

在仓库根目录验证模板、依赖去重、两种配置格式、路径、Servlet 和认证。

```text
mvn -pl :ej-initializr-spring-boot-starter,:ej-console -am package "-Dtest=ProjectGeneratorTest,InitializrApplicationTest,ConsoleServletTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

以上测试不启动生成工程。模板或版本变更后，解压、构建并启动受影响的项目。全量验证步骤如下。

1. 在 PowerShell 7.4+ 中将 `JAVA_HOME` 指向 JDK 17，把全仓构件安装到 `target/phase2-repo`。
2. 用 [phase6.ps1](../../docs/boot42/phase6.ps1) 下载并检查 34 个默认工程。传 `-WithStorage` 再生成 5 个选装文件存储的工程，其中 4 个同时启用身份管理。其他构件仓库通过 `-Repository` 指定。
3. 本地准备 `nacos/nacos-server:v3.2.2`、`postgres:16` 和 `mysql:8.4` 镜像，再给 [start-generated.ps1](../../docs/boot42/start-generated.ps1) 和 [monitor.ps1](../../docs/boot42/monitor.ps1) 传入生成目录 `-Work`。
