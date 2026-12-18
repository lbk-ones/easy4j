# Easy4j 3.0.0 · Spring Boot 4.2 迁移

Java 17 · Spring Boot 4.2.0 · Spring Framework 7.1.0 · Spring Cloud 2026.0.0 · Jackson 3.1.8

这是破坏性升级。应用和 RPC 两端使用同批构件重新编译，隔离旧缓存和会话。接入步骤见 [Starter 与依赖指南](.agents/skills/easy4j/references/boot4.md)。

## Spring Boot 4.2.0 新增弃用项

按[官方发布说明](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.2-Release-Notes#deprecations-in-spring-boot-420)逐项检查生产代码、测试、配置和生成模板。10 组中直接用到的是 `RestTemplate`。Boot 计划在 [4.4.0 移除 `RestTemplateBuilder` 和 `TestRestTemplate`](https://docs.spring.io/spring-boot/4.2/api/java/deprecated-list.html)。部署环境中的外部配置需单独核对。

| 弃用项 | 替代方式 | Easy4j 处理 |
| --- | --- | --- |
| `RestTemplate`、`TestRestTemplate` 及配套支持 | `RestClient`、`RestTestClient` | SCA、Nacos 和测试已迁移。未使用 `TestRestTemplate` |
| Spring for Apache Pulsar | Apache Pulsar 提供的 Spring 集成 | 未使用 |
| `server.forward-headers-strategy` | `server.request.header.forwarded.strategy`，`native` 改为 `web-server` | 未使用 |
| Jetty、Reactor Netty 的 `setUseForwardHeaders` | `setForwardedRequestHeaders` | 未使用 |
| `server.tomcat` 下的 `additional-tld-skip-patterns`、`redirect-context-root`、`use-relative-redirects` | 移至 `server.tomcat.servlet` 下 | 未使用 |
| `spring.mvc.pathmatch.matching-strategy` | 删除配置，路径匹配策略已固定 | 未使用该键，同时移除 MVC 拦截器的旧匹配器设置 |
| `KafkaProperties.buildProperties` | `KafkaConfigBuilder` | 未使用 |
| `RabbitProperties.determine…` | 无直接替代 API | 未使用 |
| AppOptics 指标导出 | 服务已停止 | 未使用 |
| Boot Maven 插件的 `useTestClasspath` | `testClasspath` | 未使用 |

## 同步清理的旧 API

[Boot 的 Jackson 2 自动配置](https://docs.spring.io/spring-boot/4.2/api/java/deprecated-list.html)从 4.0 起弃用，计划在 4.3.0 移除。迁至 [Jackson 3](https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.0) 后，类型、泛型引用和扩展模块使用 `tools.jackson.*`，通用注解仍用 `com.fasterxml.jackson.annotation.*`。

| 范围 | 应用改法 |
| --- | --- |
| 同步 HTTP | 注入 `@Qualifier("easy4jRestClient") RestClient`。从容器获取 `NamingServerInvoker`，用 `exe(request)` 代替 `exeMethod`。HTTP 错误保留状态和响应体。小响应[广播](ej-modules/ej-spring-cloud/readme.md)从 [Feign 的旧客户端](https://github.com/OpenFeign/feign/blob/13.17/core/src/main/java/feign/Client.java)切到共享 HC5 |
| JSON、XML 和加密 | `getMapper2()` 改为 `JacksonUtil.getMapperWithNulls()`，忽略空值用 `getMapper()`。旧写入别名改用 `toJson()`、`toBytes()`。移除 `EncryptionJson`。共享映射器不可变，扩展用 `rebuild()`。捕获 `tools.jackson.core.JacksonException` |
| MVC | 使用 `spring-boot-starter-webmvc` 和 `JacksonJsonHttpMessageConverter`。JSON 保留空字段，长整数为字符串。原始二进制和纯文本走 Spring 转换器，XML 显式用 `JacksonXmlUtil` |
| [RPC](ej-modules/ej-rpc/readme.md) 与 JWT | RPC 的 HTTP 和 Jackson 协议将 `byte[]` 编为 Base64。Netty 改用 `MultiThreadIoEventLoopGroup`，按平台选择 [NIO](https://netty.io/4.2/api/io/netty/channel/nio/NioEventLoopGroup.html) 或 [epoll](https://netty.io/4.2/api/io/netty/channel/epoll/EpollEventLoopGroup.html)。JJWT 使用独立的 Jackson 3 读写器，签发及过期时间保持数字 |
| [Redis](.agents/skills/easy4j/references/cache.md) | 使用 `GenericJacksonJsonRedisSerializer`，不启用任意类型反序列化。按需暴露缓存统计端点，新 ID 为 `easy4jcache`，默认管理路径下为 `/actuator/easy4jcache` |
| [JPA](ej-modules/ej-jpa/README.md) | [Jakarta Persistence 3.2](https://jakarta.ee/specifications/persistence/3.2/apidocs/jakarta.persistence/jakarta/persistence/Temporal.html) 弃用 `@Temporal`。审计字段改为 `LocalDateTime`。移除 Derby 预置映射和社区方言包，[Hibernate 自动识别内置方言](https://docs.hibernate.org/orm/7.2/introduction/html_single/)。自定义方言用 `spring.jpa.database-platform` |
| 自动配置 | 按 [Boot 的登记规则](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-3.0-Migration-Guide#auto-configuration-files)移除 `spring.factories` 中的旧自动配置键。Jaeger 使用 `AutoConfiguration.imports`，设置 `opentracing.jaeger.enabled=true` 启用上报，JDBC 追踪另设 `opentracing.jaeger.enable-datasource-filter=true` |
| 其他 | 空值注解改为 JSpecify。Cloud 刷新器使用带 `RefreshProperties` 的构造器。Redis SSL 键为 `spring.data.redis.ssl.enabled` |

MinIO 改为可选依赖。使用 [EasyMinio](ej-modules/ej-minio/README.md) 时显式引入 `io.github.lbk-ones:ej-minio:3.0.0`。Nacos、Elasticsearch 和 MinIO SDK 仍可能传递引入 Jackson 2，避免全局排除。

## 验证与复跑

Java 17 下以 `ac29c4b2` 为基线，开启 `maven.compiler.showDeprecation`，编译告警按源码位置去重。

| 检查 | 本轮结果 |
| --- | --- |
| 弃用 API 与配置 | Spring、Jackson 43 → 0 处，JPA、Netty、Feign 17 → 0 处。核对 422 个弃用配置键，源码和模板无命中 |
| 常规回归 | 120 个测试类，616 个用例通过。默认跳过的 1 个 MySQL 专用用例在扩展回归中通过。两组结果不累加 |
| 扩展回归 | 77 个模块构建成功。167 个测试类共 911 个用例通过，零跳过。启用 `console-example,rpc-example,ltl-example`，未选手工库、数据库变体和批量性能套件 |
| 独立应用与示例 | [ej-test](ej-test/README.md) 的 21 个用例通过。[ej-texample](ej-texample/README.md) 的 9 个可执行示例和 1 个接口库通过检查 |
| 通信与事务 | Feign 两个实例共用单连接，连续三轮均归还连接。Windows NIO 和 Linux epoll 均通过 RPC 协议、退出测试。Kiri 验证 Redis、双 Nacos、[数据库 DDL](ej-modules/ej-db-access/readme.md#单独验证一个数据库) 和 [Seata 双服务 AT](docs/boot42/seata-at/README.md) |
| [初始化器](ej-modules/ej-initializr/README.md) | 可执行包 56.78 → 47.52 MiB，缩小 16.3%，内嵌依赖 94 → 75 个。17 个模板各生成 YAML 和 Properties 工程。34 个默认工程都带 Jackson 3，其中 16 个经 `nacos-client:3.1.1` 同时带 Jackson 2 Databind |
| 生成工程 | 34 个默认工程和 5 个选装 MinIO 的工程全部启动并通过接口检查。4 个监控工程覆盖 PostgreSQL 和 MySQL，鉴权与超时统计均符合预期 |
| 选装组件 | 5 个 MinIO 组合分别用模拟 S3 服务验证读写和删除。Jaeger 通过本地 HTTP 接收端验证 Thrift 上报 |

全项目 Java 弃用告警从 94 处降至 24 处，剩余涉及 Easy4j 自身旧接口和 SQL Server 类型、JDK 反射、Dubbo 及 MyBatis-Plus。运行时，Spring Cloud Gateway 5.1.0 的 `routes`、`filters`、`predicates` 仍触发 Hibernate Validator 的 `HV000271` 提示，保留校验和告警。

以下命令复跑[常规回归](docs/boot42/phase4.ps1)和生成工程检查。用 PowerShell 7.4+ 和 JDK 17，将地址换成独立测试实例。鉴权 Nacos 使用环境变量 `NACOS_PASSWORD`。准备 `nacos/nacos-server:v3.2.2`、`postgres:16` 和 `mysql:8.4` 镜像。

```powershell
$env:DOCKER_CONTEXT = 'kiri'
./docs/boot42/phase4.ps1 -Install -RedisAddress redis://127.0.0.1:16379 `
    -NacosAddress 127.0.0.1:18848 -AuthNacosAddress 127.0.0.1:28848 `
    -SeataAddress 127.0.0.1:18091
./docs/boot42/phase6.ps1 -WithMinio
$work = (Get-ChildItem target/phase6-*/artifacts.csv | Sort-Object LastWriteTime -Descending | Select-Object -First 1).DirectoryName
./docs/boot42/start-generated.ps1 -Work $work
./docs/boot42/monitor.ps1 -Work $work
```

脚本使用 `target/phase2-repo` 隔离构件。本轮未重跑[历史压测](docs/boot42/performance/README.md)。
