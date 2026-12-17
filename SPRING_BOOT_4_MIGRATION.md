# Easy4j 迁移 Spring Boot 4.2.0

**第六阶段交付验证通过，保留 Java 17。** 分支 `codex/boot-4.2-java17-probe` 的生产 POM、启动代码和生成模板已切换到 Spring Boot 4.2.0。原始基线为 Easy4j 2.1.7（`08ee487b`）、Boot 3.5.16、Spring Framework 6.2.19、Cloud 2025.0.1、Alibaba 2025.0.0.0。当前仍使用源码版本号 2.1.7。验证构件安装在独立仓库，没有覆盖日常开发仓库中的同版本制品，也没有发布。

## 第六阶段交付与验收（2026-12-17）

升级现有服务请从 [Spring Boot 4 升级与回退指南](.agents/skills/easy4j/references/boot4.md) 开始。该指南与 [Easy4j Skill](.agents/skills/easy4j/SKILL.md) 一起随每个生成包交付。框架、应用和测试均沿用 Java 17，构建环境为 Microsoft OpenJDK 17.0.19、Maven 3.9.11 和 Windows 上的 PowerShell 7.7.0。

### 交付范围

[9 个 Starter](ej-starter/pom.xml) 包括独立初始化器与 8 个业务入口。直接启动已安装的 `ej-initializr-spring-boot-starter-2.1.7-exec.jar`，通过 HTTP 读取目录和下载 ZIP。对每套模板使用默认选项分别生成 YAML 与 Properties，保留各工程自己的父 POM。下表统计的是不同的生成工程，临时下游进程不重复计数。

| Starter | 模板 | 工程数 | 运行检查 |
| --- | --- | ---: | --- |
| ej-spring-boot-starter | api、minimal、dev | 6 | 笔记分页、OpenAPI、控制台匿名拒绝和认证访问 |
| ej-spring-nd-boot-starter | minimal、api | 4 | 无主库启动、文档和内存分页。运行包无 Spring JDBC、H2 和 ej-datasource |
| jpa-spring-boot-starter | local、migration | 4 | 真实 H2 分页、Flyway 应用 V1 后启动 Hibernate 校验 |
| dubbo3-spring-boot-starter | local、provider | 4 | 本地和外接 Nacos 模式启动及 OpenAPI。跨版本调用证据见第五阶段 |
| sca-spring-boot-starter | local、registry | 4 | 本地 API、Nacos 3.2.2 注册 orders 和 users，文档匿名请求 401、授权请求 200 |
| sca-gateway-spring-boot-starter | proxy、discovery | 4 | Netty 静态路由转发笔记分页，动态路由通过服务名读取已注册下游的文档 |
| knife4j-nacos-aggregation-starter | single、group | 4 | 单份和多份 YAML、页面、目录、Swagger 配置、真实下游 OpenAPI 和非法分组 404 |
| ej-rpc-monitor-spring-boot-starter | pg、mysql | 4 | PostgreSQL 16 和 MySQL 8.4。查询账号仅授予两张监控表 SELECT，匿名 401、认证 200，12 次调用中 11 次成功、1 次超时 |
| ej-initializr-spring-boot-starter | 独立运行 | 单独计 | 普通 JAR 保留给依赖方，exec 包完成目录读取和 34 次下载，嵌入方式及认证由集成测试覆盖 |

### 实测问题和处理

- Alibaba BOM 将 SCA 应用中的 Druid 核心降到 1.2.27，而 Boot 4 Starter 为 1.2.28。已在 [ej-bom](ej-modules/ej-bom/pom.xml) 显式管理核心版本，复核实际打包的两者均为 1.2.28。独立初始化器移除运行包内的 Lombok。修正普通 Starter 说明中的 Maven 组名、编译参数和注解处理器。
- 旧文档聚合依赖引用 `javax.servlet.Filter`，在 Jakarta 容器启动失败，直接调用 Nacos 旧配置接口在 Nacos 3 返回 404。[文档聚合模块](ej-modules/ej-knife4j-nacos-aggregation) 使用项目内 Jakarta UI、原生 Nacos 客户端和两个精确匹配的 GET 入口。保留本地路由及原生服务地址和认证配置，明确禁用时不创建客户端。按 Data ID 和数组下标合并，按命名空间、分组、服务和集群去重。覆盖下标 2 与 10 的顺序、凭据隔离和上游异常。Nacos 2.5.2 复测了文档目录，完整下游联调使用 3.2.2。
- **文档聚合仅支持读取已配置服务的文档**，未保留旧组件通过请求头转发任意业务接口的调试方式。在线调用请使用业务网关。下游需要认证时逐路由配置凭据。生成工程内的 README 和升级指南均有接入说明。
- [ej-test](ej-test/README.md) 和 [ej-texample](ej-texample/README.md) 继续独立构建。修复 ORM 调用、Mapper XML、MVC 测试、Security 7 以及订单和库存的服务入口。示例恢复 template-monitor 构建，升级 Admin，显式声明订单服务的 Seata 依赖，迁移远端 Gateway 路由配置。Druid WallFilter 会拒绝 H2 权限表的标识列语句，仅相关 H2 演示配置切换到 HikariCP。

### 制品与回退

- 对照根版本和模块清单检查 9 份安装 POM 与普通 JAR。34 个生成工程全部编译、打包并启动，入口类为 Java 17 字节码（major 61）。另生成 34 份运行时依赖树。连同初始化器共检查 35 个可执行包，Boot 4.2.0、Spring 7.1.0，SCA 应用 Cloud Commons 5.1.0。逐个比较嵌套框架 JAR 和隔离仓库的 SHA-256，839 个条目全部一致，其中含不同应用重复使用的依赖。核对每份 ZIP 内的 Skill 和升级指南与工作区一致。
- [版本回退演练](docs/boot42/rollback/README.md) 从 `08ee487b` 与当前源码分别构建，使用两个独立仓库。两代标准 API 示例的 16 份源码及资源一致，各自 31 个框架依赖逐一匹配。Boot 3.5.16 在 H2 文件库写入一条记录，4.2.0 读取、更新并新增一条，切回原始旧 JAR 后读回两条新版写入并删除。三次分页数为 1、2、0，空内容校验码均为 `A00003`，OpenAPI 认证均为 401/200。回退前后旧包 SHA-256 均为 `EAD2AB9521193F4C47336AE75737690E3ED242A0076CCCE4947DE4AA4CCAC4CE`。
- 以上回退覆盖标准 API 和同一份 H2 文件，未演练生产历史库、破坏性 DDL 或整套集群降级。正式发布前分配独立版本，留存原始应用与配置，验证数据库恢复、缓存和在途事务，再按服务灰度。

### 回归与复查

| 验证项 | 最终结果与证据 |
| --- | --- |
| 主工程 | 干净副本 `install` 71/71 成功。补充路由排序用例和独立初始化器打包调整后重新安装相关模块，27 项专项通过。最终干净副本 `verify` 71/71 成功，耗时 4 分 40 秒。指定 113 个测试类，587 项中 586 通过、0 失败、0 错误、1 条件跳过，全部使用 Java 17.0.19。见 `target/phase5-4of2gp2l.oxn.log` 及其同名报告目录，前缀沿用合并脚本 |
| MySQL 补测 | 唯一跳过项 `DynamicDDLFieldAnnotationTest.usesMysqlTypeAttributes` 在独立 MySQL 8.4 上补跑通过。相关 DDL 和 ORM 用例共 21/21 通过。见 `target/phase6-mysql.log`。专项与合并回归有重叠，不累加 |
| ej-test | 8/8 项目，21/21 测试通过。覆盖 H2、日志读写、MVC、订单、库存、账户、Admin 登录和认证。Nacos 启动器仅替换会下载并执行外部程序的组件，核对启动委派。真实 Nacos 服务使用本机隔离容器。见 `target/phase6-ej-test-release-check.log` |
| ej-texample | 14/14 项目构建通过，原目录无 JUnit 测试。[示例脚本](ej-texample/verify.ps1) 验证 1 个普通接口库、9 个可执行包及全部 9 个应用启动，覆盖权限、库存和账户数据、订单查询、网关、Admin、控制台、RPC 监控和本地消息。见 `target/phase6-ej-texample-release-check.log` 及 `ej-texample/target/verification-s3fnk1ly.yk4/` |

本轮临时服务均已回收，清理记录见 `target/phase6-cleanup.log`，未连接已有业务环境。Flyway 提示 H2 2.5.252 超出其已验证版本，Actuator 提示旧端点 ID `easy4j-cache` 含无效字符。本轮保留既有端点名称，未观察到相关回归失败。

在仓库根目录按第五阶段的[合并回归脚本](docs/boot42/phase4.ps1)执行 `-Install`，写入 `target/phase2-repo`。使用 JDK 17、PowerShell 7.4+ 和 Docker，本机预先准备 `nacos/nacos-server:v3.2.2`、`postgres:16`、`mysql:8.4` 镜像。下面的启动脚本只在回环端口使用临时容器，结束时自动回收。按需传入 `-Settings`，依赖齐全后可用 `-Offline`。

```powershell
./docs/boot42/phase6.ps1
# 自动选取刚完成制品校验的生成目录，保留本次运行的绝对路径
$work = (Get-ChildItem target/phase6-*/artifacts.csv | Sort-Object LastWriteTime -Descending | Select-Object -First 1).DirectoryName
./docs/boot42/start-generated.ps1 -Work $work
./docs/boot42/monitor.ps1 -Work $work
$repo = "-Dmaven.repo.local=$PWD/target/phase2-repo"
mvn $repo -f "$work/pom.xml" dependency:tree "-Dscope=runtime" "-DoutputFile=target/runtime-tree.txt"
mvn $repo -f ej-test/pom.xml -T 2 -fae verify
mvn $repo -f ej-texample/pom.xml -T 2 -fae verify
./ej-texample/verify.ps1
```

[回退脚本](docs/boot42/rollback/run.ps1) 还需按[基线准备步骤](docs/boot42/rollback/README.md)构建旧版。测试输出均在本地，不随源码提交。本次生成及检查见 `target/phase6-jign5dax.fqo/` 中的 `projects.csv`、`starters.csv`、`artifacts.csv`、`start-yd0ooxpi.npc/results.txt` 和 `monitor-emv0cz5k.03h/verified.log`。回退记录见 `target/phase6-rollback-euwf0qkm.vez/verified.log`。

## 第五阶段交付与验收（2026-12-17）

本轮使用 JDK 17.0.19、Maven 3.9.11、Boot 4.2.0、Spring Cloud 2026.0.0、Alibaba 2025.1.0.0 和 Dubbo 3.3.1。Nacos Server 3.2.2、Seata TC 2.5.0、Redis 7.4.12、MySQL 8.4.13 均为独立的本机临时实例。应用和测试保留 Java 17，TC 使用官方镜像内置的 Java 8 运行时。

### 实际问题与验证

| 范围 | 改动与实测 |
| --- | --- |
| Nacos 配置刷新 | 修复无别名的配置项误读空键，避免把 `true` 转为 Sentinel 的整数端口。Spring Cloud 刷新可能重置正在使用的 Druid 连接池，现以最低优先级的 `spring.cloud.refresh.never-refreshable` 排除 Hikari 和 Boot 4 的 DruidDataSourceWrapper。应用自定义列表时需保留对应类型。远端发布、变更、删除后，环境、业务回调和 HTTP 读值符合预期，刷新后仍可借用有效连接。启用鉴权的另一个实例上多 Data ID、优先级、上下文隔离等 6 项通过 |
| 注册与发现 | [SCA 生命周期测试](ej-starter/sca-spring-boot-starter/src/test/java/example/nacos5/ScaNacosLifecycleTest.java) 通过真实注册中心验证分组、主服务和别名、按服务名 HTTP 调用、关停注销和只发现模式。仅发现无需 Data ID，匿名用户不再写入空凭据。命名客户端随应用释放。另测注册事件、恢复、节点变化推送到 RPC 客户端缓存 |
| OpenFeign | 通过 Spring Cloud 的本地发现列表按服务名访问真实 HTTP 服务，校验租户头透传与清理、503 降级、恢复。RestTemplate 使用原有 Jackson 映射，避免 Jackson 3 默认转换器先处理。相同测试在旧版和新版分别通过，显式 JSON 请求中的长整数 `9007199254740993` 保留为字符串，日期格式一致。未指定内容类型时旧环境可能选 XML，新环境可能选 JSON，调用方须明确声明 `Content-Type: application/json` |
| Gateway | 路由缓存刷新成功后同步默认流控规则，路由增删保留手工规则。实测普通代理、`lb://`、Nacos 动态发现及去前缀、无实例、限流和恢复。限流响应由专用处理器先处理，业务码为 `A00025`，缺失路由维持 HTTP 200 和 `A00061`。初始化器普通代理模板关闭 Sentinel 时不会注册流控过滤器或改写全局规则 |
| Sentinel | 根据当前应用环境和配置中心开关准备规则订阅。真实 Nacos 下发 `sentinel-flow-rules`，零配额时 MVC 返回 `A00022`，推送空数组后恢复。另测注解资源及 Dubbo 调用阻断和恢复。当前 SCA 默认 MVC 资源名按路径匹配，例如 `/orders`。Dashboard、集群流控和跨节点限额未验证 |
| Dubbo 与 Easy4j RPC | 独立 JVM 分别运行旧版和新版，使用提交 `08ee487b` 的生产代码，仅对齐测试夹具。旧消费端调新提供端、新消费端调旧提供端、新版互调均通过。Dubbo 走 Nacos，Easy4j RPC 走直连 HTTP 和二进制 Kryo、Jackson。核对远端真实 Boot 版本、中文、长 ID、远端异常与后续恢复、应用配置删除回退到共享配置和注销。监控存储、查询、独立 Web 入口及控制台认证测试通过 |
| Seata 启动 | 复现仅关闭事务仍报 `config type can not be null`。Seata 2.5.0 的环境处理器依赖旧版接口。[ej-seata-boot](ej-modules/ej-seata-boot) 使用 Boot 4 环境处理器在首次读取前登记 36 项原生配置类型。Cloud 和 Dubbo 事务模块按需传递引入，SCA Starter 保持显式选配。无 TC、无额外配置来源且禁用事务时可启动，没有全局事务扫描器 |
| Seata 注册和 TCC | 两个入口共用 TC 注册参数，`easy4j.seata-nacos-group` 优先于公共组，原生独立地址不继承公共凭据。真实 TC 直连和通过 Nacos 发现均通过。Nacos 场景由测试在独立组登记 TC。单 JVM 内使用 Dubbo 远程协议，验证跨线程 XID、成功确认、异常撤销以及后续非事务调用无残留 |
| Seata AT | [独立双服务验证](docs/boot42/seata-at/README.md) 使用 OpenFeign 固定地址和两个 JVM。订单、库存分别连接同一 MySQL 实例的两个业务库。成功提交后两个库保留同一个 XID。下一次请求在两个本地事务提交且 XID 一致后主动抛错，两个不同分支均报告 `PhaseTwo_Rollbacked`。独立连接复查只剩上次提交的记录，两张 `undo_log` 均为空，复用工作线程无残留 XID |

### 回归与复跑

- **干净副本执行 Maven `install`，71/71 个项目成功，耗时 4 分 7 秒。** 指定 112 个测试类，572 项中 571 通过、0 失败、0 错误、1 条件跳过，所有 Surefire 报告使用 Java 17.0.19。相对第四阶段清单新增的 25 个测试类共 84 项全部通过。唯一跳过的 `DynamicDDLFieldAnnotationTest.usesMysqlTypeAttributes` 已在独立 MySQL 容器补跑通过，相关 DDL 与 ORM 用例共 21/21 通过。
- 初始化器原目录和模板支持显式选择 Seata，更新了生成说明和断言。通过生成接口生成 SCA、标准 JDBC、Dubbo 3 和 Gateway 四个项目，均以 Java 17 打包启动。前三个均向 TC 成功注册 TM，验证了增删改查、分页、校验、OpenAPI 未认证 401 及认证后 JSON 和 YAML。网关真实转发至生成的 SCA 服务，并检查未匹配路由。Dubbo 本地模板使用随机协议端口，验证时额外强制设置 `DUBBO_IP_TO_BIND=127.0.0.1` 会被 Dubbo 3.3.1 拒绝，移除该测试环境变量后按原模板通过。
- 本机证据位于 `target/phase5-f3itkokr.qc5.log` 及同名源码和报告目录。专项日志有 `target/phase5-wire-final-{oldnew,newold}.log`、`target/phase5-http-old3.log`、`target/phase5-dubtx-{bridge,nacos}.log`、`target/phase5-at-final.log`、`target/phase5-mysql.log` 和 `target/phase5-samples/`。专项与合并回归有重复，不累计用例数。这些输出不随源码提交。本轮临时服务已停止并确认移除，见 `target/phase5-cleanup.log`。

在仓库根目录用 PowerShell 7 和 JDK 17 准备本机独立 Redis、匿名 Nacos、已初始化账号的另一套 Nacos 和 TC。Nacos 客户端 gRPC 端口为所映射 HTTP 端口加 1000。下面的端口仅为示例。运行前将鉴权实例的 `nacos` 用户密码注入当前进程的 `NACOS_PASSWORD`。省略 `-AuthNacosAddress` 时不选择 6 项鉴权测试。请勿指向业务服务。

```powershell
./docs/boot42/phase4.ps1 -Install -RedisAddress redis://127.0.0.1:16379 `
    -NacosAddress 127.0.0.1:18848 -AuthNacosAddress 127.0.0.1:28848 `
    -SeataAddress 127.0.0.1:18091
```

[合并回归脚本](docs/boot42/phase4.ps1) 沿用第四阶段清单，增加 Nacos 和 TC 参数后执行第五阶段。支持 `-Settings` 和 `-Offline`，仅将制品写至项目内隔离仓库。另按[新旧进程互通步骤](ej-starter/dubbo3-spring-boot-starter/README.md#spring-boot-新旧进程互通)、[双服务 AT 步骤](docs/boot42/seata-at/README.md)和[单库 DDL 步骤](ej-modules/ej-db-access/readme.md#单独验证一个数据库)复跑专项。单测直连 TC 时选择 `:ej-seata-dubbo3` 的 `SeataTransactionTest`，只传 `-Ddns.seata=127.0.0.1:18091`。加上 `-Ddns.nacos=127.0.0.1:18848` 切换为经注册中心发现 TC。

### 接入、回退和边界

1. Spring Cloud 项目显式依赖 `ej-spring-cloud-seata`，Dubbo 3 项目显式依赖 `ej-seata-dubbo3`。两端开启 `easy4j.seata-enable=true`，直连配置 `easy4j.seata-registry-type=file` 和 `easy4j.seata-tc-url`。AT 额外开启 `seata.enable-auto-data-source-proxy=true`，每个业务库预建回滚表。Cloud 默认表名为 `UNDO_LOG`，使用小写表名时设置 `seata.client.undo.log-table=undo_log`。未经适配的原生 Starter 和 Seata 2.7.0 仍按第一阶段记录看待。
2. Nacos Client 3.1.1 内置日志适配器在 Logback 1.6.6 上会报告 `ModelUtil.setProperty` 警告。发现和配置功能实测可用。由宿主管理日志时可在启动 JVM 加 `-Dnacos.logging.default.config.enabled=false`，回归脚本已使用该选项。框架不强制设置全局 JVM 属性。
3. 双向互通验证使用相同服务契约和 Dubbo 3.3.1，旧、新 Nacos Client 分别为 3.0.3、3.1.1。未验证新旧版本混合参与同一全局事务、集群故障切换、XA、Saga 或生产流量。灰度时先验证环境及协议，再逐步放量。回退前停止新事务，等 TC 处理完在途分支，保留回滚表和日志，再恢复原制品、分组及规则。
4. 第六阶段已复核全部 Starter、示例和候选制品。当前仍使用同版本号的隔离构件，禁止将两代构件混入同一个应用类路径。

## 第四阶段交付与验收（2026-12-17）

本轮继续使用 Java 17.0.19、Maven 3.9.11、Spring Boot 4.2.0、Spring Data Redis 4.2.0、Redisson 4.9.0 和 Quartz 2.5.2。旧版对照使用提交 `08ee487b` 的 Boot 3.5.16 和 Redisson 3.52.0。沿用第三阶段的版本、开关和应用入口，未改动版本号或发布制品。

### 兼容性与实际修复

| 范围 | 复现与处理 | 验收证据 |
| --- | --- | --- |
| Redis 新旧互读 | 保留字符串键和 Jackson 2 值序列化，沿用普通缓存、Hash、Spring Cache 区域及会话前缀。旧进程写入带“旧”标记的样本，新进程先校验再写入“新”，最后重新启动旧进程读回 | [RedisCompatibilityTest](ej-starter/ej-spring-boot-starter/src/test/java/example/redis/RedisCompatibilityTest.java) 在独立 Redis 7.4.12 实例上核对 JSON 原文、超过 JavaScript 安全范围的长整数、闰日、带尾零的小数、中文列表、登录会话及租户 ID。Hash 命中时不允许回源 |
| TTL 与缓存 | 普通写入、条件写入把 TTL 和值一起提交。批量预先序列化，单机使用同一 Redis 事务，避免写入成功后另设 TTL 失败留下永久键。移除不随过期回收的本地键表，补上永久键首次写入的统计 | 普通缓存默认 30 分钟、Spring Cache 的 easy4j 区域 20 分钟、会话本次配置 900 秒、正常 Hash 24 小时、空 Hash 60 秒。验证毫秒到期、拒绝覆盖保留 TTL、永久键、批量序列化失败、空值删除和回源熔断。Redis 关闭时 Caffeine 的 localCache 与 sessionCache 隔离，写后 10 分钟到期 |
| Redis 分布式锁 | 原实现释放任一内层锁后清空整个线程锁栈，导致外层锁滞留到超时。现在按层释放，单键不匹配时保留当前锁，持锁栈不传给子线程 | 两个不同 Redisson 客户端验证互斥、抢占失败、嵌套多锁异常释放、公平锁、异步子线程、租期届满后由另一实例接管及拒绝原持有者解锁 |
| 数据库锁 | 原逻辑先删再检查，竞争失败也会删掉有效锁，过期抢占曾出现两个成功者。改为只对相同主键的过期记录执行条件更新，并沿用请求的租期 | [DatabaseLockTest](ej-starter/ej-spring-boot-starter/src/test/java/example/dblock/DatabaseLockTest.java) 在 H2 验证未到期的锁和永久锁保留，6 个线程竞争过期锁只有 1 个成功 |
| 幂等 | 新增兼容已有实现的 `releaseLock(key, request)` 默认方法。Redis 通过请求独有的随机值和 Lua 比较删除。数据库按键和请求原到期时间删除，接管、后台清理均以数据库条件为准 | 验证重复请求拒绝、旧请求迟到不释放新锁、异常后重试、禁用自动建表仍启用 Redis 幂等、数据库过期记录接管和清理。Redis 幂等控制请求执行期间的并发重复提交，不缓存完成结果 |
| 权限与请求清理 | Boot 4 的 RestClient 无法将 OAuth2 内省响应转换为 Jackson 2 节点，改用 Jackson 3。MVC 前置检查抛错或返回 false 时完成已通过的扩展回调并清除线程身份、令牌和链路 MDC。清理失败保留原异常 | [SauthMvcBoundaryTest](ej-modules/ej-sauth/src/test/java/easy4j/module/sauth/controller/SauthMvcBoundaryTest.java) 用 MockMvc、真实扩展和 H2 授权表覆盖匿名、请求头、租户隔离、角色和撤权、线程复用、嵌套转发及异步重派。内省校验 active、主体、受众、scope、时间窗和重复映射。外部身份源使用测试替身 |
| 加密与日志 | Java 17 的平台默认编码可能损坏中文。两个内置 RSA 提供者按既有协议使用 UTF-8，解密请求包装器报告与正文一致的字符集 | 旧版 UTF-8 对照 72 项通过，新版 GBK 和 UTF-8 各 73 项通过。两套真实依赖双向收发 1281 字节多块中文报文。固定 JSON、HMAC-SHA256、历史 JWT、脱敏、请求与操作日志、异常及异步回调通过 |
| Quartz 与任务注册 | 保留现有扫描与调度代码。通过 [QuartzStartupTest](ej-starter/ej-spring-boot-starter/src/test/java/example/schedule/QuartzStartupTest.java) 使用正常启动注解和独立顶层任务组件验证 | 14 个调度测试类、67 项通过。覆盖类与方法任务、内存和 JDBC 触发、关闭建表、重启更新 Cron 并保留参数与暂停状态、共享 H2 的双实例串行、本机 TCP 中心与 Worker、分片和执行历史 |

### 回归结果

| 执行范围 | 实际结果 |
| --- | --- |
| 默认 Maven 模块，干净工作区副本执行 `install` | **70/70 个项目成功，87 个指定测试类，486 项中 485 通过、0 失败、0 错误、1 条件跳过。** 全部 Surefire 报告使用 Java 17.0.19，耗时 2 分 55 秒 |
| Redis 交接 | Boot 3.5.16（Spring Data Redis 3.5.13）写入 → Boot 4.2.0 读取并覆盖 → Boot 3.5.16 回读及清理，三轮均成功 |
| MySQL 8.4.13 临时数据库 | 附加验证 4 项均通过。使用单独测试副本替换驱动、连接信息和过期时间样本，确认实际幂等表的时间字段精度为整秒。MySQL、MariaDB、SQL Server 代码路径对正时长向上对齐到秒，避免提前过期。后两种数据库未实测 |
| 初始化器生成工程 | 带 H2、内存 Quartz、Redis 和脱敏的应用，以及带 Redis 和脱敏的无数据源应用，均完成 Java 17 打包、启动、Redis PONG、增删改查、校验及认证后的 OpenAPI JSON/YAML。前者执行了定时心跳。模板沿用 `REDIS_URL` 和现有注解，未开启接口密文开关 |

唯一跳过的是 `DynamicDDLFieldAnnotationTest.usesMysqlTypeAttributes`，该项第三阶段已在 MySQL 上通过。本轮 MySQL 附加验证针对锁、幂等和缓存。专项验证与总回归存在重叠，计数不累加。临时容器均已清理，未连接已有业务数据库。

本机证据保存在 `target/phase4-xt4oa244.5xs.log` 及其对应的源码副本中。另见 `target/phase4-redis-{seed,upgrade,rollback}.log`、`target/phase4-crypto-wire.log`、`target/phase4-dblock-mysql-precision.log`、`target/phase4-auth-final.log` 和 `target/phase4-samples`。这些本地输出不随源码提交。

### 复跑与回退

在仓库根目录使用 PowerShell 7 和 JDK 17。指定**可清理的本机独立 Redis 测试实例**，下例中的端口应替换为本次测试端口。[第四阶段脚本](docs/boot42/phase4.ps1) 从工作区复制当前源码和测试资源，并校验实际运行的 Java 版本、测试类清单和跳过项。默认执行 `verify`。加 `-Install` 会将构件安装到项目内的 `target/phase2-repo`，便于验证生成工程。可传 `-Settings` 指定 Maven 配置，缓存齐全后可加 `-Offline`。

```powershell
$address = 'redis://127.0.0.1:16379'
& ./docs/boot42/phase4.ps1 -RedisAddress $address
```

普通回归在同一应用内写入和读取。要重放跨版本交接，保留上面的 `$address`，使用同一随机编号按以下顺序执行。旧版仅复制当前测试类，生产源码来自 Git 快照。每次交接保留的样本都带 TTL，最后一轮按编号清理。若会话已过 900 秒，重新生成编号从首轮开始。

```powershell
$run = [guid]::NewGuid().ToString()
$work = New-Item -ItemType Directory "target/exchange-$run"
git archive -o "$work/source.zip" 08ee487b pom.xml ej-modules ej-starter .agents docs/ai/application-agents.md
if ($LASTEXITCODE) { throw '导出基线失败' }
[IO.Compression.ZipFile]::ExtractToDirectory("$work/source.zip", "$work/old")
$test = 'ej-starter/ej-spring-boot-starter/src/test/java/example/redis/RedisCompatibilityTest.java'
[void][IO.Directory]::CreateDirectory((Split-Path "$work/old/$test"))
Copy-Item -LiteralPath $test -Destination "$work/old/$test"
foreach ($step in 'seed','upgrade','rollback') {
    $pom = if ($step -eq 'upgrade') { "$PWD/pom.xml" } else { "$work/old/pom.xml" }
    mvn -B -ntp -f $pom -pl :ej-spring-boot-starter -am -T 3 test `
        "-Dmaven.repo.local=$PWD/target/phase2-repo" "-Dmaven.repo.local.tail=$HOME/.m2/repository" `
        '-Dtest=RedisCompatibilityTest#exchangeCacheAndSession' '-Dsurefire.failIfNoSpecifiedTests=false' `
        "-Deasy4j.test.redis.address=$address" "-Deasy4j.test.redis.run=$run" "-Deasy4j.test.redis.step=$step"
    if ($LASTEXITCODE) { throw "交接失败 $step" }
}
```

### 上线边界和下一阶段

- 旧版节点仍会直接按键释放 Redis 幂等锁。切换和回退前先排空旧写请求，确认旧端也使用 UTF-8。Redis 账号需允许幂等比较删除脚本及单机批量写入事务。旧的按键主动释放接口仍由调用者确认所有权，业务不能在租期届满后继续假定自己独占资源。
- 本轮验证单机 Redis，未联调 Cluster、Sentinel、故障转移和生产 ACL。集群带 TTL 的批量写入只保证每个键和值的过期设置一起生效。现有 Actuator 端点 `easy4j-cache` 仍有名称警告，保留原访问路径。未覆盖生产历史数据或仓库全部测试。
- 第五阶段已验证服务发现、限流、降级、XID 传播与全局回滚，结果见文首。

## 第三阶段交付与验收（2026-12-17）

**Web 与数据访问层验收通过。** 继续使用 Java 17.0.19、Maven 3.9.11 和 Boot 4.2.0，保留第二阶段的 Cloud、Druid、MyBatis-Plus 和 Hibernate 版本。下面是本轮修复及验证到的具体边界。

| 验收项 | 复现与修复 | 验证结果 |
| --- | --- | --- |
| MVC 消息转换 | 旧回调在默认列表构建前插入 Jackson，导致纯文本请求 406、二进制请求 415，OpenAPI YAML 返回业务错误。改用 [Spring 7 的 ServerBuilder 回调](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/web/servlet/config/annotation/WebMvcConfigurer.html)，在默认列表构建后调整 JSON 顺序和 XML 转换器 | 文本、JSON 字符串和非 UTF-8 文件均按原始内容返回。文件接口需显式选择二进制媒体类型 |
| Jackson | MVC 使用 `JacksonUtil.getMapper2()`，继续支持 Jackson 2 注解与工具 API，保留空字段。Boot 的 Jackson 3 映射器独立使用 | 在原始提交 `08ee487b` 和当前分支运行相同的两个 JSON 测试，均通过。覆盖普通与厂商 JSON、泛型读取、超出 JavaScript 安全范围的整数、极小数与小数尾零、闰日、时间、未知属性和 UTF-8 字节数组 |
| OpenAPI | 修正 `EasyResult` 示例的 JSON 引号和 `cost` 字符串类型，避免整段示例退化为字符串。保留 Springdoc JSON 防二次编码逻辑 | 默认和分组的 JSON、YAML 共四个地址均验证匿名 401、认证 200、响应类型、中文摘要、请求和响应模型及示例对象。用 Jackson 3 分别解析 JSON 和 YAML |
| 网关错误 | 保留已有 HTTP 状态和 `A00061` 业务码。业务提示保留原文，框架与上游错误只返回标准状态说明，`errorInfo` 为空。已提交响应直接传播原异常 | 本机 Netty 实测未匹配路由为 HTTP 200、`message=404 NOT_FOUND`，成功请求正常转发。客户端应按业务码判断失败 |
| 本地事务 | 在 JPA Starter 中用 DynamicDDL 建表，由 Spring 事务代理统一管理 Hibernate、Easy4j ORM 和 MyBatis-Plus | 三者复用同一 JDBC 连接。各写一行，事务内读到 3 行，抛出异常后库内 0 行，重用相同主键提交后为 3 行 |
| 动态切库 | 旧注解切面在嵌套调用退出时直接清空路由，内层回滚后 `report` 变成默认库。改为在 `finally` 中恢复调用前的标识 | Druid 和 HikariCP 均通过双 H2 库验证。覆盖内外层提交与回滚、挂起后重新借连接、未知库回退、连接失败后的主库恢复。跨库 `REQUIRES_NEW` 为独立事务，不保证跨库原子性 |
| 自动建表与重启 | 同一 JVM 第二次启动时锁和日志仍可能使用首次启动后已关闭的池。内部非事务 ORM 按所属应用的实际数据源复用，使用弱引用避免保留旧池，锁和日志不再静态绑定首个 ORM | 通过多上下文隔离、建表前置、重复启动、数据库锁和日志写入、禁用内部建表等回归。DynamicDDL 覆盖预览、补列保留数据、索引和注释差异、拒绝修改视图、失败释放连接 |
| Flyway | 使用旧版历史表快照和独立文件库验证从 Flyway 11.7.2、H2 2.3.232 升级到 Flyway 12.11.0、H2 2.5.252 | V2 使用已初始化的框架表。连续启动两次均到达 V2，V1 校验和、安装时间、业务数据不变。错误 SQL 阻止启动，修正脚本后重试成功 |

### 回归结果与范围

| 执行范围 | 结果 |
| --- | --- |
| 干净源码副本的 Maven verify（默认模块，指定回归测试） | 70/70 个项目成功，53 个测试类，354 个用例，353 通过，失败和错误均为 0。1 个 MySQL 专用用例按条件跳过 |
| 独立 MySQL 8.4.13 容器 | 21/21 通过，包含默认回归跳过的 `usesMysqlTypeAttributes` |
| 独立 PostgreSQL 16.16 容器 | 20 个适用用例全部通过，跳过 1 个仅针对 MySQL 的 ENUM 和 SET 用例 |
| 生成工程 | 标准 H2、无数据源、JPA、Quartz、Flyway、SCA 六个应用完成增删改查、分页、空值校验及 OpenAPI JSON/YAML 请求。Quartz 触发心跳，网关作为第七个工程，完成错误响应和实际转发验证 |

数据库两轮分别使用相同的三个测试类，覆盖 Mapper 事务回滚、批量唯一键冲突后整批回滚、自增键回填、建表和增列。各轮计数有重叠，不能相加作为独立用例数。只使用本次创建的临时容器，结束后已确认删除。未连接已有业务数据库。

本地证据位于 `target/phase3-final.log`、`target/phase3-final` 中各模块的 Surefire 报告、`target/phase3-boot3-retry.log`、`target/phase3-mysql-maven/maven.log`、`target/phase3-postgres-maven/maven.log` 及 `target/phase3-samples`。可重复执行的回归包含 [Flyway 11 历史快照](ej-starter/ej-spring-boot-starter/src/test/resources/fixtures/flyway-11-history.sql)。生成工程使用本分支隔离安装的构件，未部署或发布。

### 在当前分支复跑第三阶段

在仓库根目录打开 PowerShell 7，确认 `mvn -v` 显示 Java 17。保留完整的 `.agents` 和 `docs/ai/application-agents.md`。本次使用项目内的隔离仓库和已缓存的外部依赖。首次运行可能需要联网下载。

```powershell
$repo = Join-Path $PWD 'target/phase2-repo'
$tests = @(
    'EnvironmentChainTest,GlobalExceptionHandlerTest,ProjectGeneratorTest,InitializrApplicationTest'
    'JpaEnvironmentTest,DataSourceSwitchTest,ScheduleDefaultsTest,DispatchIntegrationTest'
    'CommentIntegratorTest,ContextIsolationTest,SingleEasy4J4jContextTest,ConnectionResolveTest'
    'LogbackApplicationTest,LogbackEnvironmentTest,Easy4jJsonFormatterTest,RedisCacheWithFallbackTest'
    'IdempotentSchedulingTest,ScheduleRegistrationTest,SpringCloudContextRefresherTest'
    'NacosRefreshTest,NacosEnvironmentTest,SeataEnvironmentTest,Easy4jSeataEnvironmentTest'
    'NoDataSourceStarterTest,DisabledDatabaseTest,RpcMonitorWebAutoConfigurationTest'
    'WebMvcSerializationTest,GatewayResponseTest,RoutingTransactionTest,SharedTransactionTest'
    'DatabaseMigrationTest,DynamicDDLDialectTest,DynamicDDLFieldAnnotationTest,DynamicDDLTest'
    'OrmInternalTest,OpDdlCreateTableTest,DdlSqlTest,CommonOpDdlIndexImplTest,AccessUtilsTest'
    'OrmExecutorTest,OrmNamedSqlTest,OrmMapperDialectTest,OrmPluginTest,OrmServiceTest'
    'OrmSqlBuilderTest,OrmMetricsPluginTest,H2DialectTest,DatabaseVariantTest,PageDialectTest'
    'SchemaDirectoryTest,RequestLogTest,RequestLogBatchWriterTest,EncryptionRequestLogIntegrationTest'
) -join ','
mvn -B -ntp -fae -T 3 "-Dmaven.repo.local=$repo" verify "-Dtest=$tests" "-Dsurefire.failIfNoSpecifiedTests=false"
```

验证单独的 MySQL 或 PostgreSQL 时，先按[数据库测试说明](ej-modules/ej-db-access/readme.md#单独验证一个数据库)配置独立测试库的地址和凭据。使用 `-Dddl.database=MYSQL` 或 `-Dddl.database=POSTGRESQL`，无需开启整组开发库。用例会创建、修改并清理测试对象。

### 第三阶段兼容边界

- MVC 的 `long`、`Long`、`BigInteger` 仍写成字符串，`BigDecimal` 保留十进制数字。JSON 中的 `byte[]` 表示 UTF-8 文本。Spring 7 已将 Jackson 2 消息转换器标记为待移除，后续迁移到 Jackson 3 前需复用本轮样本验证调用方、缓存和 RPC 的双向兼容性。
- Flyway 12.11.0 提示其已验证的 H2 上限为 2.3.232。2.5.252 通过了本轮历史迁移与重启测试。其他生产数据库的历史脚本、Oracle、SQL Server、DB2、远程文档聚合和浏览器 UI 仍需单独验证。本次没有执行仓库全部测试。
- 第四阶段已验证 Redis、锁、幂等、权限、加密及调度，结果见文首。第五阶段已补充 Seata 真实 TC 和全局回滚验证。

## 第二阶段交付与验收（2026-12-17）

在 Windows、Microsoft JDK 17.0.19、Maven 3.9.11 下，从当前工作区复制源码、完整的 `.agents` 和初始化器应用指南到空目录，重新编译、运行定向回归、打包并隔离安装。**默认构建 70/70 个项目成功，26 个测试类共 161 个用例通过，失败、错误、跳过均为 0**。检查所有 Surefire 报告的 Java 版本均为 17.0.19，所有 1,702 个生产 `.class` 的主版本号均为 61。独立初始化器的可执行 JAR 重新打包成功。

| 验收范围 | 通过用例 | 核对的行为 |
| --- | ---: | --- |
| 启动、配置与上下文 | 55 | 环境处理器由 Boot 实例化，配置优先级、异常传播、注解默认值、禁用注入、多上下文与连接参数解析 |
| 完整 Starter | 3 | 无 JDBC 和驱动时启动、OpenAPI 结构、YAML 和 bootstrap.properties 禁用内部建表及调度 |
| MVC、生成器与监控 | 23 | 异常响应、两种配置格式、生成内容与预览、独立初始化器、RPC 监控认证 |
| 数据源、JPA 与调度 | 26 | 动态切库、复合主键注释、Derby 方言、会话上下文、Quartz 可选依赖与调度注册 |
| 日志、缓存与幂等 | 30 | 文本与 JSON 日志、Redis 故障回源、无数据源时幂等策略 |
| 配置刷新与服务治理 | 24 | Cloud 上下文、本地 Nacos 配置刷新、Dubbo 与 Cloud 的 Seata 属性映射。未连接真实服务 |

### 已落地的改动

* [根 POM](pom.xml) 和 [依赖管理](ej-modules/ej-bom/pom.xml) 使用 Boot 4.2.0、Framework 7.1.0、Cloud 2026.0.0、Alibaba 2025.1.0.0、Commons Lang 3.21.0。AOP 切到 AspectJ Starter，保留 MyBatis-Plus 3.5.16，改用 Boot 4 Starter，`ej-base` 继续用 provided，`ej-mybatisplus` 保留运行时依赖。Druid 1.2.28、springdoc 3.3.0、[Spring Boot Admin 客户端 4.2.0](https://github.com/codecentric/spring-boot-admin/releases/tag/4.2.0)、Redisson 4.9.0 与 Spring Data 4.2 已在打包应用中核对。
* 迁移 24 份 `spring.factories`、环境处理器接口、BootstrapContext、默认属性源、Web 服务事件以及 MVC、WebFlux、数据库和 Quartz 自动配置。Boot 4 默认使用 Jackson 3，`ej-common` 显式保留 Jackson 2 的 Java 时间模块，供现有 JacksonUtil 和 JacksonXmlUtil 使用。Logback 1.6 的转换器使用供应器注册。Hibernate 7 的集成器、事务会话和社区方言已适配。Quartz 仍由应用按需引入。
* [普通入口](ej-modules/ej-base/src/main/java/easy4j/infra/base/starter/Easy4JStarter.java) 仍可创建数据源，默认排除 3 个 Redis 自动配置。[无数据源入口](ej-modules/ej-base/src/main/java/easy4j/infra/base/starter/Easy4JStarterNd.java) 即使类路径存在 H2 也排除 4 个 JDBC 自动配置。回归测试发现，旧写法在合并注解时会被 `@AliasFor` 的空数组覆盖。现在由 `excludeName` 提供默认类名，生产代码无需引用可选模块的类。使用 `exclude` 追加配置，显式指定 `excludeName` 时需保留所需的默认项。
* SCA 原始独立工程因依赖路径较短选中 Cloud Commons/Context 5.0.0 和 Nacos 1.4.2，触发 Boot 版本校验。现在配置中心模块显式依赖受管的 Cloud Commons/Context，SCA 与网关的 Sentinel 数据源同时声明受管的 Nacos 客户端。含 Cloud 模块的生成工程还会导入同版本 `ej-bom-springboot`。直接使用 SCA Starter 和导入 BOM 的工程都已验证 Cloud 5.1.0、Nacos 3.1.1，保留兼容校验。
* **Seata 改为显式接入。** `sca-spring-boot-starter` 不再传递 `ej-spring-cloud-seata`，勾选事务后初始化器才添加依赖。第二阶段时仅关闭事务仍有配置来源问题。第五阶段已补充可选启动适配并通过真实 TC 的提交和回滚验证。

### 生成应用实测

通过独立初始化器的 `/generate` 下载工程，用 JDK 17 执行 `mvn package` 和 `java -jar`。标准 H2、无数据源、JPA、Quartz、Flyway、SCA 本地模板均完成笔记新增、修改、详情、分页、删除和复查。空正文返回业务码 `A00003`，未认证的 OpenAPI 请求返回 401，认证后返回 200，文档包含 `/api/notes`。Quartz 心跳实际触发，Flyway 在 H2 应用 V1。第七个工程为 WebFlux 网关，经 Netty 将 `POST /api/notes/page` 转发给独立无数据源应用并读到预置记录。

网关访问未匹配路由时，现有异常处理器记录 404，外层 HTTP 仍返回 200。本阶段保留原有错误响应契约，第三阶段已补充业务码与响应内容回归。上述测试没有覆盖全部测试类、外部数据库升级、真实 Redis 与缓存互读、Admin 注册、Nacos 服务、Dubbo 调用、Seata 全局事务或新旧节点混部。Spring ORM 已标记 Derby 枚举待移除，升级时需复核。

### 在当前源码复跑第二阶段

在根目录打开 PowerShell 7，确认 `mvn -v` 显示 Java 17。以下命令使用独立的 Maven 仓库，不依赖第一阶段的临时目录。首次运行需要下载依赖。仅验证构建时可将 `install` 改为 `verify`。验证生成项目时沿用同一个 `$repo`，确保它加载本分支构件。

```powershell
$repo = Join-Path $PWD 'target/phase2-repo'
$tests = @(
    'EnvironmentChainTest,ConnectionResolveTest,ContextIsolationTest,SingleEasy4J4jContextTest'
    'NoDataSourceStarterTest,DisabledDatabaseTest,GlobalExceptionHandlerTest'
    'ProjectGeneratorTest,InitializrApplicationTest,RpcMonitorWebAutoConfigurationTest'
    'DataSourceSwitchTest,CommentIntegratorTest,JpaEnvironmentTest'
    'DispatchIntegrationTest,ScheduleDefaultsTest,ScheduleRegistrationTest'
    'LogbackApplicationTest,LogbackEnvironmentTest,Easy4jJsonFormatterTest'
    'RedisCacheWithFallbackTest,IdempotentSchedulingTest,SpringCloudContextRefresherTest'
    'NacosRefreshTest,NacosEnvironmentTest,SeataEnvironmentTest,Easy4jSeataEnvironmentTest'
) -join ','
mvn -B -ntp -fae -T 3 "-Dmaven.repo.local=$repo" install "-Dtest=$tests" "-Dsurefire.failIfNoSpecifiedTests=false"
```

本次复用了本地依赖缓存，补齐 Boot 打包插件后离线执行。不要仅复制 Java 源码做回归，初始化器打包还需要仓库中的 `.agents` 和 `docs/ai/application-agents.md`。本机最终日志位于 `target/phase2-final.log`，测试报告位于 `target/phase2-final` 各模块的 `target/surefire-reports`，生成应用记录位于 `target/phase2-generator`，无 BOM 的 SCA 对照位于 `target/phase2-sca-direct`。这些本地输出不随源码提交。

第二阶段的启动检查已纳入第三阶段回归。Web 响应与数据库验证的最新结果见文首。

## 第一阶段结论（2026-12-17）

以下保留升级前的验证记录。用 Java 17 在隔离副本应用兼容改动后，默认 Maven 构建的 70 个项目均通过，4 个测试类的 35 个用例全部通过。原始生产 POM 直接换版本会失败，Seata 和 Redisson 有独立的启动阻塞。第二阶段已按上述方案处理默认启动路径。

| 需要决策的事项 | 实测结果 | 建议 |
| --- | --- | --- |
| 保留 Java 17 | 基线和目标的 Surefire 报告均为 17.0.19，抽查 Easy4JStarter.class 主版本号均为 61 | 保持 JDK、编译和字节码目标不变 |
| Seata 是否随默认应用引入 | 2.5.0 和 2.7.0 在 Boot 4.2.0 下无显式配置来源时启动失败，设置 `seata.enabled=false` 仍失败。移除依赖后其余 MVC 组件启动成功 | 第二阶段隔离可选依赖，第五阶段对 2.5.0 完成启动适配及真实回滚验证 |
| Redis 适配 | Redisson 3.52.0 引用旧 RedisProperties，4.9.0 能创建延迟连接客户端 | 用 4.9.0 做下一轮候选，验证缓存、锁和新旧数据互读后再切换 |
| MyBatis-Plus 是否同步升到 3.5.19 | 3.5.16 已有 Boot 4 Starter，在其他模块同样适配的前提下保留原 MyBatis-Plus Java 代码即可通过全部生产编译。3.5.19 要改类型路径和 SQL 注入方法签名 | 先切换 Starter，拆开处理库版本升级 |
| 微服务和文档组件 | Cloud 兼容检查开启时，Gateway、Nacos、Feign、Sentinel 的隔离网关能启动。Dubbo 3.3.1 能完成装配。springdoc 3.3.0 配合 Knife4j 4.4.0 通过本地端点检查 | 暂无依据要求同步升级 Dubbo 和 Knife4j，保留真实服务和自定义转换器回归 |

### 构建和启动证据

验证使用 Windows、Microsoft JDK 17.0.19、Maven 3.9.11、PowerShell 7。先观察未经适配的失败，再逐步调整 Git 快照中的 POM、源文件、SPI 和测试。依赖下载曾遇 Central 超时，使用项目原有阿里云 Central 镜像补齐。沙箱中两组 MVC 测试的 Mockito 附加进程均停滞，最终在沙箱外用新快照离线复跑。以下结果来自最终构建和 Surefire XML，网络和沙箱故障均未计作版本回归。

| 检查 | 3.5.16 原始基线 | 4.2.0 已适配副本 |
| --- | --- | --- |
| 默认 Maven reactor | 70 成功 | 70 成功 |
| EnvironmentChainTest | 14 通过 | 14 通过 |
| GlobalExceptionHandlerTest | 9 通过 | 9 通过 |
| ProjectGeneratorTest | 10 通过 | 10 通过 |
| InitializrApplicationTest | 2 通过 | 2 通过 |
| 失败 / 错误 / 跳过 | 0 / 0 / 0 | 0 / 0 / 0 |

独立初始化器在回环地址真实启动了两个场景，覆盖独立入口、控制台认证、预览、生成及异常输入。测试命令只选择上表四个类。没有跑所有测试、编译所有生成工程或发布制品。生成器测试通过仅说明模板、清单和压缩包满足现有断言。隔离启动项目未加载全部 Easy4j Starter，也没有验证外部 Redis、Nacos、Dubbo、数据库、Seata TC 或新旧服务混部。

### 已复现的改造点

| 步骤 | 首次遇到的问题 | 让验证继续的改动 |
| --- | --- | --- |
| Maven 模型 | [ej-bom-springboot](ej-modules/ej-bom/ej-bom-springboot/pom.xml) 失去 `spring-boot-starter-aop` 版本管理，引发下游大量缺版本提示 | 切换到 `spring-boot-starter-aspectj`。模型恢复后 70 个项目可解析依赖树 |
| 通用工具与环境扩展 | JacksonUtil、JacksonXmlUtil 缺少 `com.fasterxml.jackson.datatype.jsr310`，独立 Nacos 客户端找不到旧的环境处理器接口 | 在 ej-common 显式补 Jackson 2 时间模块，迁移接口和 24 份注册键。这里只保留旧工具编译和行为，不代表 Jackson 3 全量迁移完成 |
| 启动及自动装配 | ej-base 等模块引用旧 BootstrapContext、WebServer 事件、Redis、JDBC、Web、Flyway、Hibernate 和 Quartz 包名 | 调整包名和类名，给 ej-base 增加 provided 的 spring-boot-data-redis，切换 Druid 和 MyBatis-Plus 的 Boot 4 Starter，引入 Flyway Starter |
| 进一步编译 | 首轮包名适配后 61 成功、4 失败、5 跳过，失败模块为 ej-jaeger、ej-schedule、ej-jpa、ej-mybatisplus | Logback 1.6.6 改为 DEFAULT_CONVERTER_SUPPLIER_MAP，补 spring-boot-quartz。Hibernate 7.4.15.Final 调整 SpringSessionContext、Integrator、Component.getProperties() 和社区 Derby 方言。MyBatis-Plus 3.5.19 移动 ServiceImpl 与 MybatisSqlSessionFactoryBean，getMethodList 增加 Configuration |
| 测试与模板 | multipart 构造器类型不再匹配，初始化器测试使用旧 Servlet 上下文包，ProjectGeneratorTest 第 68 行检测到清单仍为 3.5.16 | 测试参数改用 AbstractMockHttpServletRequestBuilder<?>，迁移 Servlet 上下文包，更新 catalog.json 中的 Boot 和 JDBC 排除类名 |

注意 ej-bom 原来给旧 MyBatis-Plus Starter 管理了 provided 范围。直接把该管理项替换成 Boot 4 坐标，会把 ej-mybatisplus 的 Starter 也变成 provided。验证脚本只替换使用方，由 MyBatis-Plus BOM 管理新坐标，ej-base 自身继续使用 provided。原先 ej-config-api、ej-nacos-client-3.X 和 ej-spring-cloud-pure-nacos 的测试依赖固定在 spring-cloud-context 4.3.x，第二阶段已改用 Cloud BOM 的受管版本。

### 复现方法

在仓库根目录运行 [verify.ps1](docs/boot42/verify.ps1)。脚本从原始提交 `08ee487b` 导出新副本到 target，不对已经升级的源码重复应用第一阶段替换。每次均输出目录和 build.log，tree 模式另在各模块 target 中保留 tree.txt。可传 `-Settings 路径`，已缓存时加 `-Offline`。以下命令逐条执行，标为预期失败的命令将返回非零状态。

```powershell
# JAVA_HOME 指向已安装的 JDK 17
$verify = './docs/boot42/verify.ps1'
& $verify -Stage Baseline -Goal test
& $verify -Stage Versions -Goal validate  # 预期失败，AOP Starter
& $verify -Stage AspectJ -Goal compile    # 预期失败，Jackson 和 Nacos
& $verify -Stage Starters -Goal compile   # 预期失败，Boot 类型迁移
& $verify -Stage Imports -Goal compile    # 预期失败，定位剩余模块
& $verify -Stage Control -Goal tree
& $verify -Stage Control -Goal test
& $verify -Stage Control -Goal compile -KeepMybatisVersion
```

上游组合的执行方法、失败特征和边界详见 [Cloud 与 Seata 验证](docs/boot42/cloud/README.md) 和 [Dubbo、Redis 与文档验证](docs/boot42/middleware/README.md)。这些脚本仅用于验证，不能直接替代后续正式适配。

## 目标与边界

目标组合为 [Boot 4.2.0](https://docs.spring.io/spring-boot/system-requirements.html)、Framework 7.1.0、Servlet 6.1 和 [Cloud 2026.0.0](https://spring.io/blog/2026/11/20/spring-cloud-2026-0-0-has-been-released/)。[Alibaba 的版本表](https://sca.aliyun.com/docs/2025.x/overview/version-explain/)将 2025.1.0.0 对应到 Boot 4.0.x 和 Cloud 2025.1.x。在 4.2.0 上必须验证实际解析版本和运行行为。不能用关闭 Spring Cloud 兼容检查来证明适配成功。

建议保留 2.x 稳定线，Boot 4 作为独立主版本候选。初估核心单体 8～14 人天，覆盖常用生产功能 15～25 人天，全功能 25～45 人天。三项是累积范围，包含测试，不含等待上游修复的时间。以上为升级前的累计估算。六个阶段均已完成，正式上线前仍需评估生产历史数据、集群和跨版本事务灰度。

## 分阶段实施与验收

| 阶段 | 修改范围 | 通过条件 |
| --- | --- | --- |
| 1. 兼容性验证（已完成） | 在隔离目录重放原构建，覆盖 BOM、Starter、编译和最小启动。优先验证 Alibaba、Dubbo、Redisson、Knife4j、Seata，记录原始失败和单项替换的对照结果 | 识别首个失败及下游独立问题，给出可重跑步骤、证据与未覆盖项。禁止发布、连接生产或覆盖本地同版本 Easy4j 构件 |
| 2. 核心启动（已完成） | 调整根 POM、ej-bom、ej-bom-springboot，按需拆分依赖。依次迁移 ej-common、ej-context、ej-base。更新环境处理器接口和注册键、BootstrapContext、自动配置排除类与顺序 | EnvironmentChainTest、普通和无数据源启动、配置优先级、启动失败传播、多上下文隔离均通过 |
| 3. Web 与数据访问（已完成） | 适配 MVC 转换器、OpenAPI、Druid、MyBatis-Plus、Hibernate、Flyway，保持 ORM 和动态 DDL 契约 | EasyResult、异常响应、日期和精度、OpenAPI JSON/YAML、事务回滚、动态切库、自动建表与历史迁移脚本通过 |
| 4. 基础能力（已完成） | 迁移 Redis、缓存、权限、锁、幂等、加密、日志、Quartz 和任务扫描 | 旧缓存双向读写、TTL、权限边界、任务注册、签名及序列化快照一致 |
| 5. 微服务（已完成） | 联调 Nacos、OpenFeign、Gateway、Sentinel、Dubbo、Seata、RPC 监控 | 隔离中间件下验证配置刷新、注册发现、调用与降级、限流、XID 传播、全局回滚、新旧端互通 |
| 6. 交付（已完成） | 同步 9 个 Starter、初始化器目录及模板、示例、Easy4j Skill 和用户升级指南 | 17 套模板的两种格式均在 JDK 17 上打包启动，ej-test 与 ej-texample 独立验证通过，制品核对与标准 API 原包回退通过 |

## 迁移依据与后续复核

* 按 [Boot 4.0 迁移指南](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)、[4.1](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.1-Release-Notes) 和 [4.2](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.2-Release-Notes) 发布说明核对模块拆分。将 AOP Starter 切到 AspectJ，显式补齐 Flyway 等自动配置模块。检查 JDBC、Redis、WebMVC、WebFlux、Quartz、JPA 相关注解和字符串类名。
* 迁移到 [org.springframework.boot.EnvironmentPostProcessor](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/EnvironmentPostProcessor.html)，同步 24 份 spring.factories。保留 Easy4jEnvironmentFirst 在 ConfigData 加载前后的次序。检查 LocalBootstrapConfig、Easy4JStarter 和 Easy4JStarterNd，验证禁用组件仍不注册。
* 实测 Framework 7.1.0 的 spring-core 仍提供 org.springframework.core.type.classreading，ej-context、ej-schedule 和 OpenFeign 无需切换元数据包即可编译。保留扫描行为回归。调整 Hibernate 7 的 SpringSessionContext 与 CommentIntegrator，按 [Integrator 签名](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/integrator/spi/Integrator.html) 接受 BootstrapContext。
* [Jackson 3 为默认实现](https://docs.spring.io/spring-boot/reference/features/json.html)。第三阶段已验证 MVC 和 OpenAPI 的数据格式，第四阶段已验证单机 Redis 数据互读，第五阶段已验证新旧节点 RPC 互通。保留旧 TypeReference 等调用入口，逐步迁移 JacksonUtil 和序列化器。生产自定义类型和历史样本完成验证后再决定是否取消过渡层。
* 保留 [MyBatis-Plus](https://baomidou.com/getting-started/install/) 3.5.16，第三阶段已验证 [Druid](https://github.com/alibaba/druid/releases) 1.2.28 的 Boot 4 Starter 和 [springdoc](https://github.com/springdoc/springdoc-openapi/releases) 3.3.0。核对 ej-base 的 provided 依赖、ej-common 的 Knife4j 引入路径和 [Redisson 的 Spring Data 适配模块](https://redisson.pro/docs/integration-with-spring/)。
* 更新 ej-initializr 的 catalog.json、pom.xml.tpl 及生成配置中的 spring.autoconfigure.exclude。保留 Java 17、启动注解、配置键、默认值和接口线上的数据格式。

## 回退原则

第一阶段只使用隔离副本，不执行 install 或 deploy。正式切换前保存 2.x 制品、配置、数据库和缓存样本。先灰度无状态应用，再扩展到有状态服务。发现配置优先级变化、历史数据不可读或分布式事务异常时停止扩大范围，切回配套的旧制品与配置。数据库变更须预先验证向后兼容和恢复方案。
