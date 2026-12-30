# ej-spring-boot-starter

用于带主库的 Spring MVC 服务。本分支使用 **Easy4j 3.0.5、Spring Boot 4.2.0、Java 17**。无主库请选[轻量 Starter](../ej-spring-nd-boot-starter/README.md)。迁移或回退时使用[同批构建的制品](../../.agents/skills/easy4j/references/boot4.md)。

[启动](#启动类) · [关闭建表](#关闭系统表初始化和数据库轮询) · [Nacos](#使用-nacos-做配置中心) · [业务分层](#包结构) · [配置速查](#配置速查) · [请求日志](#请求日志配置)

## Maven 依赖

新项目可用[初始化器](../../ej-modules/ej-initializr/README.md)生成标准 API。已有 Boot 4.2.0 项目设置 `easy4j.version=3.0.5`，按下例声明 Starter 和 JDBC 驱动。H2 仅供本地演示，部署时换成实际驱动。升级时请核对[数据库驱动和 Excel 依赖](../../.agents/skills/easy4j/references/boot4.md#精简-spring-boot-4-应用的运行依赖)。

```xml
<dependencies>
    <dependency>
        <groupId>io.github.lbk-ones</groupId>
        <artifactId>ej-spring-boot-starter</artifactId>
        <version>${easy4j.version}</version>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-validation</artifactId>
    </dependency>
    <dependency>
        <groupId>com.h2database</groupId>
        <artifactId>h2</artifactId>
        <scope>runtime</scope>
    </dependency>
</dependencies>
```

使用 Lombok 和 MapStruct 时，按 [POM 模板](../../ej-modules/ej-initializr/src/main/resources/easy4j-initializr/templates/pom.xml.tpl)配置编译器和打包插件。开启 `parameters`，按 Lombok、`lombok-mapstruct-binding` 0.2.0、MapStruct 1.6.3、Boot 配置处理器的顺序声明注解处理器。打包时将 `mainClass` 改为应用入口，排除 Lombok。

## 启动类

在应用根包用 `@Easy4JStarter` 启动，见[完整入口与可选注解](../../.agents/skills/easy4j/references/startup.md)。本地 `application.properties` 可用内存 H2，进程退出即丢失数据。

```properties
easy4j.server-name=demo-service
easy4j.server-port=8080
easy4j.data-source-url=jdbc:h2:mem:demo@sa:
easy4j.flyway-enable=false
easy4j.disabled.db.autoddl=true
```

- 代码生成用 `@EnableCodeGen`，本机访问 `http://127.0.0.1:8080/e4j/cg/index.html`。
- 限流用 `@EnableEasy4jSentinelResource`，在各接口声明与规则同名的 `@SentinelResource`。

## 关闭系统表初始化和数据库轮询

`easy4j.disabled.db.autoddl` 默认 `false`。启动前在本地或首次读取的 Nacos 配置中设为 `true`，重启生效，已有表保留。

| 范围 | 关闭后的行为 |
| --- | --- |
| 内部表和后台任务 | 跳过建表、数据库幂等清理、请求与操作日志写库、工作节点登记、Leaf 号段预加载和刷新、本地消息投递、数据库会话定期清理 |
| JDBC Quartz | 强制 `spring.quartz.jdbc.initialize-schema=never` 和 `spring.quartz.auto-startup=false`，停止建表和集群轮询 |
| 仍可运行 | 内存 Quartz、Redis 幂等、业务访问预建表、连接池校验、独立启用的 Flyway 迁移 |

见 [DisabledDatabaseTest](src/test/java/io/github/lbkones/bootstarter/DisabledDatabaseTest.java)。单体和 DNS 应用默认加载 `bootstrap` 与 `application` 的 properties、yml 或 yaml 文件。同目录同层级下后者优先。显式指定 `spring.config.name` 时按该名称加载。

## 使用 Nacos 做配置中心

Nacos 3 需显式引入同版本 `io.github.lbk-ones:ej-nacos-client-3.X`。敏感值通过环境变量提供。

```properties
easy4j.server-name=xxx
easy4j.nacos-url=${NACOS_ADDR}@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=${NACOS_NAMESPACE}
easy4j.nacos-group=xxx
easy4j.data-ids=xxx-${ENVIRONMENT}.properties
```

分组优先级为 Data ID 的 `?group=`、`easy4j.nacos-config-group`、`easy4j.nacos-group`。配置与发现分项优先于通用地址、分组和命名空间。通用命名空间默认 `public`，兼容旧键 `easy4j.nacos-name-space`。详见[配置中心](../../ej-modules/ej-config/README.md)。

## 包结构

以[订单 CRUD](../../.agents/skills/easy4j/references/application.md)为例，启动类放根包，按下表拆分职责。

| 目录 | 职责 |
| --- | --- |
| `controller`、`controller/req` | HTTP 路由和请求模型。仅在控制器包装一次 `EasyResult.ok(data)`，无数据用 `EasyResult<Void>` 和 `EasyResult.ok(null)` |
| `service`、`service/impl` | 接口返回业务结果，事务放实现层。批量写入校验主键、唯一键与更新行数，失败回滚 |
| `mapper`、`domains` | [Easy4j ORM](../../ej-modules/ej-db-access/readme.md) 的 Mapper 与实体。通过 `@OrmMapperScan` 注册 `IDBAccessBase<T>` 子接口 |
| `dto`、`mapstruct` | 请求、实体与响应分开定义。用 Lombok、`@Schema` 描述字段，用 MapStruct 和 `TransferMapper` 转换 |
| `api` | Dubbo 或 Feign 的共享契约 |

### Controller 规则

写接口同时加 `@WebIdempotent` 和 `@RequestLog`。查询按需记日志。幂等默认按 `X-Access-Token` 区分，缺失时注意全局作用域。见[控制器模板](../../ej-modules/ej-initializr/src/main/resources/easy4j-initializr/templates/NoteController.java.tpl)。

- `@Operation` 描述操作，`@ControllerModule` 分组，`@GlobalApiResponses` 和 `@ApiResponse` 描述响应。
- `@GlobalXAccessToken` 声明文档调试请求头。实际鉴权按[认证模块](../../ej-modules/ej-sauth/README.md)配置。仅对公开接口使用 `@NoLogin`，类上声明会影响整个类。
- `CheckUtils.checkByLambda(req, OrderReq::getId)` 校验字段。业务错误用稳定消息键和 `EasyException.wrap`，按[异常与校验说明](../../.agents/skills/easy4j/references/webmvc.md)处理。
- 在 `src/main/resources/i18n/` 同步维护 `messages.properties`、`messages_zh_CN.properties`、`messages_en_US.properties`，用相同索引传参，如 `B00002=任务{0}不存在`。

### MyBatis-Plus 项目

实体用 `@TableName`、`@TableId`，Mapper 加 `@Mapper` 并继承 `BaseMapper<T>`。服务接口继承 MyBatis-Plus 的 `IService<T>`，实现继承 `BaseServiceImpl<M, T>`。分页用 `PageDto` 和 `EQueryWrapper`，排序后转 `EasyPageRes`。查询排除软删除记录，复制前清理主键，更新前清理客户端传入的审计字段。

Mapper XML 放在 `classpath:mappers/{数据库名}/**/*.xml`，`namespace` 使用 Mapper 全限定名。

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="your.service.mapper.YourMapper">
    <resultMap id="BaseResultMap" type="your.service.domains.YourEntity">
        <id column="IDE_KEY" jdbcType="VARCHAR" property="ideKey" />
        <result column="EXPIRE_DATE" jdbcType="TIMESTAMP" property="expireDate" />
    </resultMap>
</mapper>
```

工具见 [ej-pure 速查](../../.agents/skills/easy4j/references/tool-index.md)。跨模块状态用 [Easy4jContext](../../ej-modules/ej-context/README.md)，线程与执行器用 `Easy4jThreads`，缓存降级用 [RedisCacheWithFallback](../../.agents/skills/easy4j/references/cache.md)。

## 配置速查

下表列常用键，实际默认值和别名见 [EjSysProperties](../../ej-modules/ej-base/src/main/java/io/github/lbkones/base/properties/EjSysProperties.java) 及子对象。连接串、空密码、ACL 与分项覆盖见[中间件连接指南](../../docs/connections.md)。

### 服务、数据库与 HTTP

| 配置 | 用途 |
| --- | --- |
| `easy4j.server-name`、`easy4j.server-port` | 对应 `spring.application.name`、`server.port`，HTTP 默认端口 8080 |
| `easy4j.server-desc`、`easy4j.author` | 服务说明和负责人 |
| `easy4j.dev`、`easy4j.env`、`easy4j.default-i18n` | 开发标志、远程配置文件环境后缀、默认语言 `zh_CN` |
| `easy4j.data-source-url` | 主库，如 `jdbc:postgresql://db:5432/app@user:${DB_PASSWORD}` |
| `easy4j.h2-enable`、`easy4j.h2-url` | 内置 H2 默认关闭。控制台 `easy4j.h2-console-username` 和 `easy4j.h2-console-password` 默认均为 `easy4j`，勿对外暴露 |
| `easy4j.dynamic-data-source.enabled` | [动态数据源](../../ej-modules/ej-datasource/readme.md)默认关闭，忽略 `@DataSource` 并使用主库。开启后，指定未注册库名的代理调用在业务执行前抛出 `IllegalStateException` |
| `easy4j.db-access-not-cache-schema` | 默认 `false`，缓存表结构 |
| `easy4j.enable-print-sys-db-sql`、`easy4j.db-request-log-enable` | 系统 SQL 打印和请求日志入库，默认均开启 |
| `easy4j.flyway-enable`、`easy4j.flyway-checksum-disabled` | 迁移开关和禁用校验开关，属性默认分别为 `false`、`true`。部署前核对 Linux 环境和独立 Flyway 配置 |
| `easy4j.seed-ip-segment` | 多网卡时按 IP 前缀（如 `10`）选地址，检查各节点工作 ID 唯一，避免雪花主键冲突 |
| `easy4j.cors-reject-enable`、`easy4j.cors-allow-domains` | 跨域开关和逗号分隔的域名列表 |
| `easy4j.cache-http-content-length`、`easy4j.print-request-log` | 请求体缓存默认 5 MiB，简要日志默认关闭 |

### 认证、Redis 和 Nacos

| 前缀 | 子键和默认行为 |
| --- | --- |
| `easy4j.sauth.` | 省略 `accounts` 时默认 `enabled=false`、`server=false`、`register-to-nacos=true`、`session-storage-type=db`、`session-repeat-strategy=default`。`scan-package-prefix` 默认启动类所在包 |
| 同上 | 配置 `accounts` 后默认 `enabled=true`、`server=true`、`register-to-nacos=false`、`session-storage-type=jvm-memory`、`session-repeat-strategy=new`。显式值逐项优先。`enabled=false` 关闭认证，启用认证且 `server=false` 时作为客户端，不使用本地列表 |
| 同上 | 本地[固定账号](../../ej-modules/ej-sauth/README.md#固定账号登录)使用默认用户加载器，关闭内置 RBAC。从 `accounts[0]` 连续编号，每项填写 `username`、`password`。省略 `username-cn` 时，显示名默认使用该账号的 `username`。空列表会导致启动失败 |
| 同上 | `accounts[0].disabled=true` 仅禁用第一个账号，默认 `false`。应用环境[刷新固定账号列表](../../ej-modules/ej-sauth/README.md#动态更新固定账号)后，新增和禁用在下次认证时生效 |
| 同上 | [业务接口前缀](../../ej-modules/ej-sauth/README.md#业务接口前缀)用 `api-prefix`，默认空。指定 `/api/v1` 时登录地址为 `/api/v1/sauth/login` |
| 同上 | 配置 `accounts` 并省略 `jwt-secret` 时，自动生成当前应用的 [JWT 签名密钥](../../ej-modules/ej-sauth/README.md#jwt-签名密钥与会话)。重启后更换，多实例或需跨重启验签时应显式配置相同密钥 |
| 同上 | 口令用 `access-tokens`。省略 `accounts` 时，`jwt-secret` 沿用框架默认值，用户实现 `user-impl-type` 可选 `default` 或 `extra`，`cache-authority=false` |
| 同上 | [会话存储](../../ej-modules/ej-sauth/README.md#会话与-cookie)选 `redis` 还需启用 Redis，否则回退到 `db`。有效期 `session-expire-time-seconds=10800`，续期窗口 `session-refresh-time-remaining=600`，单位秒 |
| 同上 | 单实例认证端可用 `session-storage-type=jvm-memory`，不建会话表。`session-memory-max-size` 默认 1024，须为正整数。被淘汰或重启后需重新登录 |
| 同上 | `session-repeat-strategy` 取 `default` 或 `public` 共用会话，`new` 新建，`reject` 拒绝，`kick` 踢出旧会话 |
| 同上 | `token-use-cookie`、`token-use-cookie-httponly`、`token-use-cookie-secure` 默认关闭。`token-use-cookie-domain` 默认空，`token-use-cookie-path=/`，`token-use-cookie-same-site=Lax` |
| `easy4j.redis-` | `enable=false`，`server-url` 格式为 `host:port@[username:]password`。`connection-type` 默认 `Single`，可选 `Sentinel`、`Cluster`。连接池 `min-ide-size=30`、`connection-pool-size=500` |
| `easy4j.nacos-` | 通用 `url`、`group`、`namespace`。独立配置与发现分别用 `config-`、`discovery-` 加 `url`、`username`、`password`、`group`、`namespace` |
| 同上 | `config-strict=false`，`config-file-extension=properties`。多个 `easy4j.data-ids` 用逗号分隔 |
| `easy4j.` | `force-register-to-registry=false`，默认不强制注册本机 |

### 可选组件

下表除 `seata.*` 外均加 `easy4j.` 前缀。先确认已引入相应模块。

| 组件 | 配置 |
| --- | --- |
| Sentinel | `sentinel-flow-count` 为阈值，`sentinel-flow-grade-type` 取 1 按 QPS、0 按线程。熔断用 `sentinel-degrade-count`、`sentinel-degrade-time`（秒）和 `sentinel-degrade-grade-type`（0 响应时间、1 异常比例、2 异常次数） |
| Sentinel 控制台 | `sentinel-dashboard-enable=false`，地址 `sentinel-dashboard-url`，本地端口 `sentinel-runtime-port` |
| Spring Cloud | `enable-sca` 默认关闭，SCA Starter 默认开启。网关流控用 `sca-gateway-flow-qps` |
| Seata | `seata-enable`、`seata-nacos-cluster`、`seata.tx-service-group`、`seata.registry.type`。Nacos 用 `seata.registry.nacos.server-addr`、`seata.registry.nacos.group`，地址默认复用 Easy4j Nacos |
| XXL-Job | `xxl-job-enable=false`，`xxl-job-admin-url` 可追加 `@令牌`。替换 `xxl-job-access-token` 的默认值 `default_token` |
| [Quartz](../../ej-modules/ej-schedule/README.md) | `schedule.print-log` 和 `schedule.restart-check-delete` 默认开启，后者控制重启时清理已删除任务的触发器 |
| 文档与监控 | `knife4j-nacos-aggregation=false`，聚合路由用 `knife4j-nacos-routers`。配置 `admin-server-url` 启用 Admin 客户端，`metrics-enable` 控制指标采集 |
| 存储与开发 | `elasticsearch-url` 可追加 `@用户名:密码`。引入 [ej-storage](../../ej-modules/ej-storage/README.md) 后用 `storage.url` 或 `storage.locations` 配置目录和 S3 兼容存储，原 `EasyMinio` 继续使用 `minio-url`。生成器用 `code-gen` |

### 请求日志配置

[Logback 应用日志](../../ej-modules/ej-log/README.md#logback-应用日志)默认写入 `./logs`。`easy4j.logback.console-format` 和 `easy4j.logback.file-format` 默认 `text`，也支持 `json`、`ecs`、`gelf`、`logstash`。目录用 `easy4j.log-path`。`easy4j.logback.file-enabled=true` 提供默认文件，显式指定的文件名和目录优先。附加字段 `easy4j.logback.mdc-keys` 默认空。`easy4j.simple-link-tracking`、`easy4j.seata-tx-log` 默认关闭。

```yaml
easy4j:
  db-request-log-enable: true
  cache-http-content-length: 5242880
  request-log:
    write-mode: sync
    sample-rate: 1.0
    slow-millis: 1000
    batch:
      queue-size: 10000
      size: 100
      flush-millis: 1000
    max-parameter-bytes: 16384
    executor:
      core-size: 2
      max-size: 4
      queue-size: 500
    rules:
      - method: GET
        path: /api/temporary/**
        include-unannotated: true
        mode: PRINT
        sample-rate: 0.1
      - method: POST
        path: /api/orders/preview
        mode: PRINT
      - path: /api/orders/internal/**
        mode: OFF
      - path: /api/orders/**
        mode: DB
        sample-rate: 0.2
    cleanup:
      enabled: true
      cron: "0 0 2 * * *"
      zone: Asia/Shanghai
      retention-days: 7
      batch-size: 500
      max-batches: 20
```

- 路径首条命中，具体路径放在通配前。`OFF` 关闭，`PRINT` 打印，`DB` 写库。`include-unannotated` 可纳入无注解接口。`@RequestLog` 默认写库，`writeToDb=false` 强制打印。`db-request-log-enable=false` 仅跳过 DB。
- `sync` 先插入再更新。无注解接口同步写库或打印时在请求开始采样，未命中时即使失败或变慢也不补记。`async` 在请求结束后采样入队，执行中查不到记录。业务失败、HTTP 失败和慢请求全保留，规则采样率覆盖全局。批次等待 10 毫秒至 10 秒。
- 队列满时提交失败，同步记录可能缺少完成状态。异步队列关闭时拒收，进程异常、数据库持续故障或关闭超时可丢记录。计数见 `RequestLogBatchWriter.metrics()`、`LogInterceptor.getWriteMetrics()`。
- 文件只记元信息，文本与未知类型默认只记长度，超限参数留摘要。核查密码和令牌脱敏。清理任务默认持锁分批删除，保留七个自然日。路径、写入模式、采样与保留天数随环境读取，线程池、批次队列和清理调度在组件创建时生效。
