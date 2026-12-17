# Easy4j 迁移 Spring Boot 4.2.0

**2026-12-17 · 六阶段验收记录，未发布。** 升级应用先读[升级与回退指南](.agents/skills/easy4j/references/boot4.md)。下文记录 `codex/boot-4.2-java17-probe` 的兼容结论、实测范围和复跑方法。

| 环境 | 基线 `08ee487b` | 迁移分支 |
| --- | --- | --- |
| Easy4j 源码 | 2.1.7 | 3.0.0 |
| Boot / Framework | 3.5.16 / 6.2.19 | 4.2.0 / 7.1.0 |
| Cloud / Alibaba | 2025.0.1 / 2025.0.0.0 | 2026.0.0 / 2025.1.0.0 |

两代构件分别安装到独立 Maven 仓库。目标组合为 [Boot 4.2.0](https://docs.spring.io/spring-boot/system-requirements.html)、Framework 7.1.0、Servlet 6.1 和 [Cloud 2026.0.0](https://spring.io/blog/2026/11/20/spring-cloud-2026-0-0-has-been-released/)。[Alibaba 的版本表](https://sca.aliyun.com/docs/2025.x/overview/version-explain/)将 2025.1.0.0 对应到 Boot 4.0.x 和 Cloud 2025.1.x。在 4.2.0 上必须验证实际解析版本和运行行为。不能用关闭 Spring Cloud 兼容检查来证明适配成功。

## 验收结果

各阶段是重叠的定向回归，不能累加。验证环境为 Windows、Microsoft JDK 17.0.19、Maven 3.9.11、PowerShell 7.7.0。

| 阶段 | 构建成功 | 测试通过 / 总数 | 另行验证 |
| --- | ---: | ---: | --- |
| 1 兼容性 | 70/70 | 35/35 | 对照基线与适配副本，启动独立初始化器 |
| 2 核心 | 70/70 | 161/161 | 1,702 个生产类的字节码版本均为 61 |
| 3 Web 与数据 | 70/70 | 353/354 | MySQL 8.4.13 通过 21 项，PostgreSQL 16.16 通过 20 项适用测试 |
| 4 缓存、权限与任务 | 70/70 | 485/486 | Redis 三轮交接，MySQL 锁与幂等补测 4 项 |
| 5 微服务 | 71/71 | 571/572 | 双向跨版本调用、真实 TC 提交与回滚 |
| 6 交付 | 71/71 | 586/587 | 113 个测试类，34 个生成工程，35 个可执行包 |

末轮唯一跳过的 `DynamicDDLFieldAnnotationTest.usesMysqlTypeAttributes` 已在独立 MySQL 8.4 补跑通过。[ej-test](ej-test/README.md) 构建 8/8、测试 21/21，Nacos 启动器只验委派。[ej-texample](ej-texample/README.md) 构建 14/14，无 JUnit，[示例脚本](ej-texample/verify.ps1)验证 1 个接口库和 9 个应用。

### Starter 与生成工程

独立初始化器通过 HTTP 生成 17 套模板，每套各测 YAML 与 Properties。保留工程自身的父 POM，核对 ZIP 内的 [Skill](.agents/skills/easy4j/SKILL.md)、指南、运行依赖树和 JAR。839 个嵌套框架构件的 SHA-256 均与隔离仓库一致，含跨工程复用。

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

## 升级时需要保留的行为

### 1. 构建与启动

- [根 POM](pom.xml) 和 [依赖管理](ej-modules/ej-bom/pom.xml) 切换到 AspectJ Starter。MyBatis-Plus 3.5.16 改用 Boot 4 Starter，仅 `ej-base` 使用 `provided`。应用自行补 Quartz 核心。
- 迁移 24 份 `spring.factories`，保留 `Easy4jEnvironmentFirst` 相对 ConfigData 的顺序。Logback 1.6 用供应器注册转换器。Hibernate 7 的会话、集成器和社区方言同时适配。
- [普通入口](ej-modules/ej-base/src/main/java/easy4j/infra/base/starter/Easy4JStarter.java) 默认排除 3 项 Redis 自动配置，[无数据源入口](ej-modules/ej-base/src/main/java/easy4j/infra/base/starter/Easy4JStarterNd.java) 即使有 H2 也排除 4 项 JDBC 自动配置。用 `exclude` 追加，显式设置 `excludeName` 时保留默认项。
- SCA 和网关使用受管 Cloud Commons/Context 5.1.0、Nacos Client 3.1.1。含 Cloud 的生成工程导入 `ej-bom-springboot`。Druid 核心与 Starter 对齐到 1.2.28。仅相关 H2 权限示例因 WallFilter 拒绝标识列语法改用 HikariCP。

### 2. Web 与数据访问

- MVC 通过 Spring 7 的 `ServerBuilder` 配置消息转换，保留 `JacksonUtil.getMapper2()`、Jackson 2 注解、Java 时间模块与空字段。Boot 的 Jackson 3 映射器独立。文本、二进制、默认及分组 OpenAPI JSON/YAML 均已验证。
- MVC 的 `long`、`Long`、`BigInteger` 仍写成字符串，`BigDecimal` 保留十进制数字。JSON 中的 `byte[]` 表示 UTF-8 文本。Spring 7 已将 Jackson 2 消息转换器标记为待移除，后续迁移到 Jackson 3 前需复用本轮样本验证调用方、缓存和 RPC 的双向兼容性。
- 网关未匹配路由仍为 HTTP 200、`A00061`、`404 NOT_FOUND`。上游错误不返回堆栈，已提交响应直接传播原异常。
- Hibernate、Easy4j ORM、MyBatis-Plus 共用事务连接。Druid 与 HikariCP 的嵌套路由在 `finally` 恢复，锁和日志按实际数据源取 ORM，避免应用重启后复用关闭的池。
- 实测 Mapper 回滚、批量唯一键冲突、自增键、建表和增列。Flyway 11.7.2 / H2 2.3.232 升至 12.11.0 / 2.5.252 后可重启，但新版 H2 超过 Flyway 已验证上限。生产脚本、Oracle、SQL Server 和 DB2 需另验。

### 3. 缓存、身份与调度

- [RedisCompatibilityTest](ej-starter/ej-spring-boot-starter/src/test/java/example/redis/RedisCompatibilityTest.java) 在 Redis 7.4.12 上验证 Boot 3 写、Boot 4 改、Boot 3 回读。保留字符串键、Jackson 2 值和会话前缀。普通缓存 30 分钟，`easy4j` 区域 20 分钟，Hash 24 小时、空 Hash 60 秒。本次会话 900 秒。关闭 Redis 时两类本地缓存隔离，写后 10 分钟到期。
- Redis 锁按层释放，持锁栈不传给子线程。幂等通过随机值和 Lua 比较删除，只防执行期间的重复提交。[DatabaseLockTest](ej-starter/ej-spring-boot-starter/src/test/java/example/dblock/DatabaseLockTest.java) 验证 6 线程抢占过期锁只有 1 个成功。数据库幂等按键和原过期时间删除。MySQL 正时长向上对齐到秒，MariaDB、SQL Server 同路径未实测。
- [SauthMvcBoundaryTest](ej-modules/ej-sauth/src/test/java/easy4j/module/sauth/controller/SauthMvcBoundaryTest.java) 覆盖租户隔离、撤权、异步重派和线程复用。OAuth2 内省改用 Jackson 3，身份源为测试替身。请求中断清除身份、令牌和 MDC，保留原异常。
- RSA 两端使用 UTF-8，双向验证 1,281 字节中文报文。旧版 UTF-8 通过 72 项，新版 GBK 和 UTF-8 各 73 项，含签名、历史 JWT、脱敏与日志。
- Quartz 2.5.2 的 67 项调度用例覆盖内存与 JDBC、禁用建表、重启保留参数和暂停状态、共享库串行、分片、Worker 与执行历史。见 [QuartzStartupTest](ej-starter/ej-spring-boot-starter/src/test/java/example/schedule/QuartzStartupTest.java)。

### 4. 微服务与分布式事务

- Nacos 刷新后保留 Hikari 和 DruidDataSourceWrapper。自定义 `spring.cloud.refresh.never-refreshable` 时保留这两项。[SCA 生命周期测试](ej-starter/sca-spring-boot-starter/src/test/java/example/nacos5/ScaNacosLifecycleTest.java) 覆盖注册、别名、按名调用、只发现和注销。宿主管理日志时可用 `-Dnacos.logging.default.config.enabled=false` 避开 Logback 1.6.6 的 `ModelUtil.setProperty` 警告。
- OpenFeign 明确 `Content-Type: application/json`，避免旧环境选择 XML。验证租户头清理、长整数、503 降级和恢复。Gateway 刷新路由保留手工规则，限流返回 `A00025`。Sentinel 下发 `sentinel-flow-rules` 零配额时 MVC 返回 `A00022`，推送空数组恢复。
- Dubbo 3.3.1 走 Nacos，Easy4j RPC 验证直连 HTTP 和二进制 Kryo、Jackson。两代 JVM 双向互调通过。Dubbo 本地模板使用随机端口，移除 `DUBBO_IP_TO_BIND=127.0.0.1`。
- [文档聚合模块](ej-modules/ej-knife4j-nacos-aggregation) 改用 Jakarta UI 和原生 Nacos 客户端。仅允许读取已配置下游的文档，逐路由配置凭据，业务调试走网关。Nacos 2.5.2 只验目录，3.2.2 验证下游。

**Seata 需显式引入。** `seata.enabled=false` 不能修复旧环境处理器的 `config type can not be null`。[ej-seata-boot](ej-modules/ej-seata-boot) 为 2.5.0 登记原生配置类型，未验证 2.7.0。

Spring Cloud 项目显式依赖 `ej-spring-cloud-seata`，Dubbo 3 项目显式依赖 `ej-seata-dubbo3`。两端开启 `easy4j.seata-enable=true`，直连配置 `easy4j.seata-registry-type=file` 和 `easy4j.seata-tc-url`。AT 额外开启 `seata.enable-auto-data-source-proxy=true`，每个业务库预建回滚表。Cloud 默认表名为 `UNDO_LOG`，使用小写表名时设置 `seata.client.undo.log-table=undo_log`。未经适配的原生 Starter 和 Seata 2.7.0 仍按第一阶段记录看待。

`easy4j.seata-nacos-group` 优先于公共组，独立地址不继承公共凭据。Dubbo TCC 验证跨线程 XID、确认和撤销。[独立双服务验证](docs/boot42/seata-at/README.md) 中订单和库存共用 XID，异常后两个分支均为 `PhaseTwo_Rollbacked`，回滚表为空，复用线程无残留。

## 复跑

在根目录确认 `mvn -v` 使用 JDK 17。保留 `.agents` 和 `docs/ai/application-agents.md`。下面使用 PowerShell 7.4+ 和隔离仓库 `target/phase2-repo`。**只连接可清理的测试实例。**

### 合并回归与交付

准备独立 Redis、匿名 Nacos、鉴权 Nacos 和 Seata TC。Nacos gRPC 端口为 HTTP 端口加 1000。用 `NACOS_PASSWORD` 提供鉴权实例的 `nacos` 密码，省略 `-AuthNacosAddress` 会跳过 6 项测试。[合并回归脚本](docs/boot42/phase4.ps1) 支持 `-Settings` 和 `-Offline`。

```powershell
./docs/boot42/phase4.ps1 -Install -RedisAddress redis://127.0.0.1:16379 `
    -NacosAddress 127.0.0.1:18848 -AuthNacosAddress 127.0.0.1:28848 `
    -SeataAddress 127.0.0.1:18091
```

交付脚本需要 Docker 和 `nacos/nacos-server:v3.2.2`、`postgres:16`、`mysql:8.4` 镜像。临时容器仅绑定回环地址，结束时回收。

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

专项复测见 [新旧进程互通步骤](ej-starter/dubbo3-spring-boot-starter/README.md#spring-boot-新旧进程互通)、[双服务 AT 步骤](docs/boot42/seata-at/README.md) 和 [单库 DDL 步骤](ej-modules/ej-db-access/readme.md#单独验证一个数据库)。`SeataTransactionTest` 直连 TC 用 `-Ddns.seata=127.0.0.1:18091`，加 `-Ddns.nacos=127.0.0.1:18848` 改为注册中心发现。

<details>
<summary>分阶段复跑 · 原始基线、核心和 Web</summary>

[verify.ps1](docs/boot42/verify.ps1) 从 `08ee487b` 导出副本，部分步骤预期失败。上游组合的执行方法、失败特征和边界详见 [Cloud 与 Seata 验证](docs/boot42/cloud/README.md) 和 [Dubbo、Redis 与文档验证](docs/boot42/middleware/README.md)。这些脚本仅用于验证，不能直接替代后续正式适配。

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

核心启动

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

Web 和数据访问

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

</details>

<details>
<summary>Redis 跨版本读写和回退</summary>

使用同一随机编号依次运行 `seed`、`upgrade` 和 `rollback`。旧版仅替换测试类。最后一轮按编号清理，超过 900 秒需换编号重跑。

```powershell
$address = 'redis://127.0.0.1:16379'
& ./docs/boot42/phase4.ps1 -RedisAddress $address
```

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

</details>

## 回退原则

备份原制品、配置、数据库和缓存样本，优先灰度无状态服务。配置优先级变化、历史数据不可读或事务异常时停止放量。排空旧写请求，等待 TC 处理在途分支，保留回滚表和日志，再恢复配套的制品、配置、分组与规则。

- [版本回退演练](docs/boot42/rollback/README.md) 记录了原验收结果。两代示例 16 份源码及资源一致，各自 31 个框架依赖匹配。升级再回退，H2 记录数为 1 → 2 → 0，旧包 SHA-256 始终为 `EAD2AB9521193F4C47336AE75737690E3ED242A0076CCCE4947DE4AA4CCAC4CE`。当前回退脚本的两代版本校验尚未对齐，复跑前见演练说明。
- 该演练只覆盖标准 API 与 H2 文件库。生产历史库、破坏性 DDL、整集群降级、混合版本全局事务、XA 和 Saga 均需另验。
- 旧节点按键释放幂等锁，过租期后不能假定仍然独占。Redis 账号需允许 Lua 比较删除和单机批量事务。集群只保证单键与 TTL 一起写入，未实测 Cluster、Sentinel、故障转移和生产 ACL。
- 保留现有 `easy4j-cache` 路径，Actuator 仍会报告端点名称警告。

## 迁移依据与后续复核

* 按 [Boot 4.0 迁移指南](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)、[4.1](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.1-Release-Notes) 和 [4.2](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.2-Release-Notes) 发布说明核对模块拆分。将 AOP Starter 切到 AspectJ，显式补齐 Flyway 等自动配置模块。检查 JDBC、Redis、WebMVC、WebFlux、Quartz、JPA 相关注解和字符串类名。
* 迁移到 [org.springframework.boot.EnvironmentPostProcessor](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/EnvironmentPostProcessor.html)，同步 24 份 spring.factories。保留 Easy4jEnvironmentFirst 在 ConfigData 加载前后的次序。检查 LocalBootstrapConfig、Easy4JStarter 和 Easy4JStarterNd，验证禁用组件仍不注册。
* 实测 Framework 7.1.0 的 spring-core 仍提供 org.springframework.core.type.classreading，ej-context、ej-schedule 和 OpenFeign 无需切换元数据包即可编译。保留扫描行为回归。调整 Hibernate 7 的 SpringSessionContext 与 CommentIntegrator，按 [Integrator 签名](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/integrator/spi/Integrator.html) 接受 BootstrapContext。
* [Jackson 3 为默认实现](https://docs.spring.io/spring-boot/reference/features/json.html)。第三阶段已验证 MVC 和 OpenAPI 的数据格式，第四阶段已验证单机 Redis 数据互读，第五阶段已验证新旧节点 RPC 互通。保留旧 TypeReference 等调用入口，逐步迁移 JacksonUtil 和序列化器。生产自定义类型和历史样本完成验证后再决定是否取消过渡层。
* 保留 [MyBatis-Plus](https://baomidou.com/getting-started/install/) 3.5.16，第三阶段已验证 [Druid](https://github.com/alibaba/druid/releases) 1.2.28 的 Boot 4 Starter 和 [springdoc](https://github.com/springdoc/springdoc-openapi/releases) 3.3.0。核对 ej-base 的 provided 依赖、ej-common 的 Knife4j 引入路径和 [Redisson 的 Spring Data 适配模块](https://redisson.pro/docs/integration-with-spring/)。
