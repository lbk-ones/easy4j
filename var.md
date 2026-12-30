# Easy4j 常用配置

[中间件连接简写与迁移规则](docs/connections.md) · [完整配置定义](ej-modules/ej-base/src/main/java/io/github/lbkones/base/properties/EjSysProperties.java) · [认证配置](ej-modules/ej-base/src/main/java/io/github/lbkones/base/properties/SauthProperties.java)

按功能查找完整键名。默认值受所选 Starter 和启动参数影响。连接凭据用环境变量或密钥配置源提供。

## 应用与 Web

| 配置键 | 用途与默认值 |
| --- | --- |
| `easy4j.dev` | 开发模式，默认关闭 |
| `easy4j.author` | 业务负责人 |
| `easy4j.server-port` | 端口，对应 `server.port`，通常为 8080 |
| `easy4j.server-name` | 应用名，对应 `spring.application.name` |
| `easy4j.server-desc` | 服务描述 |
| `easy4j.seed-ip-segment` | 多网卡时按 IP 前缀选择雪花 ID 节点，如 `10.` |
| `easy4j.cors-reject-enable`、`easy4j.cors-allow-domains` | 全局跨域策略和允许域名，多个域名用逗号分隔 |
| `easy4j.cache-http-content-length` | 请求体缓存上限，默认 5 MiB |
| `easy4j.default-i18n` | 默认语言 `zh_CN` |
| `easy4j.code-gen` | 代码生成选项 |

## 数据库与迁移

| 配置键 | 用途与默认值 |
| --- | --- |
| `easy4j.data-source-url` | 数据源，格式为 `JDBC 地址@用户名:密码` |
| `easy4j.dynamic-data-source.enabled` | [动态数据源](ej-modules/ej-datasource/readme.md)默认关闭，忽略 `@DataSource` 并使用主库。开启后严格检查指定库名 |
| `easy4j.dynamic-data-source.datasource.report.url` | 动态库连接串，`report` 为 `@DataSource("report")` 使用的路由标识 |
| `easy4j.db-access-not-cache-schema` | 设为 `true` 跳过动态表 schema 缓存，默认缓存 |
| `easy4j.h2-enable`、`easy4j.h2-url` | 启用 H2 并指定地址，默认关闭 |
| `easy4j.h2-console-username`、`easy4j.h2-console-password` | H2 控制台账号和密码，默认均为 `easy4j`，仅限本机演示 |
| `easy4j.flyway-enable` | Flyway 开关。Linux 环境处理器默认启用，其他环境按需设为 `true` |
| `easy4j.flyway-checksum-disabled` | 默认 `true`，跳过校验和检查。启用校验后修改已执行脚本可能导致启动失败 |

## Nacos 与服务发现

| 配置键 | 用途与默认值 |
| --- | --- |
| `easy4j.enable-sca` | 启用 Spring Cloud Alibaba，SCA Starter 默认启用 |
| `easy4j.env` | 远程配置文件的环境后缀 |
| `easy4j.nacos-url`、`easy4j.nacos-username`、`easy4j.nacos-password` | 注册和配置中心的公共地址、用户名、密码 |
| `easy4j.nacos-group`、`easy4j.nacos-namespace` | 公共分组与命名空间，命名空间默认 `public` |
| `easy4j.nacos-config-url`、`easy4j.nacos-config-username`、`easy4j.nacos-config-password` | 配置中心专用地址与凭据 |
| `easy4j.nacos-config-group`、`easy4j.nacos-config-namespace` | 配置中心分组与命名空间 |
| `easy4j.nacos-config-strict` | 严格加载配置，默认关闭 |
| `easy4j.nacos-config-file-extension` | 远程文件扩展名，默认 `properties` |
| `easy4j.data-ids` | 多个 Data ID 用逗号分隔。跨组写作 `data-id?group=XXX_GROUP` |
| `easy4j.nacos-discovery-url`、`easy4j.nacos-discovery-username`、`easy4j.nacos-discovery-password` | 注册中心专用地址与凭据 |
| `easy4j.nacos-discovery-group`、`easy4j.nacos-discovery-namespace` | 注册中心分组与命名空间 |
| `easy4j.force-register-to-registry` | 强制注册本机服务 |
| `easy4j.knife4j-nacos-aggregation`、`easy4j.knife4j-nacos-routers` | 文档聚合开关及路由，默认关闭 |

## 认证与会话

| 配置键 | 用途与默认值 |
| --- | --- |
| `easy4j.sauth.enabled`、`easy4j.sauth.server` | 配置 `accounts` 时默认均开启，否则默认均关闭。`enabled=false` 关闭认证。启用认证且 `server=false` 时作为客户端，不使用本地列表 |
| `easy4j.sauth.api-prefix` | [业务接口前缀](ej-modules/ej-sauth/README.md#业务接口前缀)，默认空。配置 `/api/v1` 后登录地址为 `/api/v1/sauth/login`。Nacos HTTP 客户端与认证端配置相同值 |
| `easy4j.sauth.oauth2.server-enabled`、`code-ttl-seconds`、`access-token-ttl-seconds` | [单点登录与令牌内省](ej-modules/ej-sauth/OAUTH2.md) 默认关闭，授权码 90 秒，访问令牌 3600 秒 |
| `easy4j.sauth.login.*`、`easy4j.sauth.oauth2.login.*` | [登录标识、密码规则、锁定、改密与挑战](ej-modules/ej-sauth/LOGIN.md)，单点登录按字段继承 |
| `easy4j.sauth.oauth2.portal-*` | [登录页模板、品牌与样式](ej-modules/ej-sauth/PORTAL.md) |
| `easy4j.sauth.jwt-secret` | 配置 `accounts` 时默认在当前 Spring `Environment` 生成并复用随机 [JWT 签名密钥](ej-modules/ej-sauth/README.md#jwt-签名密钥与会话)，重启后更换。显式值优先。省略 `accounts` 时沿用框架默认值 |
| `easy4j.sauth.session-expire-time-seconds`、`easy4j.sauth.session-refresh-time-remaining` | 有效期 10800 秒，续期窗口 600 秒 |
| `easy4j.sauth.session-storage-type` | [会话存储](ej-modules/ej-sauth/README.md#会话与-cookie)在配置 `accounts` 时默认 `jvm-memory`，否则默认 `db`。显式选择 `redis` 需要启用 Redis 组件，否则回退到 `db` |
| `easy4j.sauth.session-memory-max-size` | JVM 内存会话上限，默认 1024 条，须为正整数。按最近最少使用原则淘汰，重启后全部失效 |
| `easy4j.sauth.accounts` | 默认启用本地[固定账号登录](ej-modules/ej-sauth/README.md#固定账号登录)，[六项默认值](ej-modules/ej-sauth/README.md#接入前准备)可逐项覆盖。本地固定账号要求默认用户加载器、关闭内置 RBAC 和非空列表，空列表不会回退到用户表 |
| `easy4j.sauth.accounts[0].username`、`easy4j.sauth.accounts[0].username-cn`、`easy4j.sauth.accounts[0].password` | 从 0 连续编号，每项填写登录名和密码。省略 `username-cn` 时，显示名默认使用该账号的 `username`。仅允许列表内账号登录 |
| `easy4j.sauth.accounts[0].disabled` | 默认 `false`。设为 `true` 时只禁用该账号，登录提示“账号已禁用”（`A00055`）。应用环境[刷新账号列表](ej-modules/ej-sauth/README.md#动态更新固定账号)后，新增和禁用在下次认证时生效 |
| `easy4j.sauth.user-impl-type` | 省略 `accounts` 时，`default` 使用内置用户表，`extra` 由应用提供加载器 |
| `easy4j.sauth.cache-authority` | 缓存权限列表 |
| `easy4j.sauth.register-to-nacos` | 服务端向 Nacos 注册并提供内部 HTTP 接口。配置 `accounts` 时默认关闭，否则默认开启 |
| `easy4j.sauth.scan-package-prefix` | 权限检查包前缀，默认启动类所在包 |
| `easy4j.sauth.session-repeat-strategy` | 配置 `accounts` 时默认 `new`，每次登录新建会话，否则默认 `default`。显式值优先，`default` 和 `public` 复用有效会话，`reject` 拒绝重复登录，`kick` 撤销旧会话后新建 |
| `easy4j.sauth.access-tokens` | 访问令牌列表。以 `$` 开头时从环境变量取值 |
| `easy4j.sauth.token-use-cookie` | 改用 Cookie 传递令牌 |
| `easy4j.sauth.token-use-cookie-httponly`、`easy4j.sauth.token-use-cookie-secure` | HttpOnly 和 Secure 开关，Secure 要求 HTTPS |
| `easy4j.sauth.token-use-cookie-domain`、`easy4j.sauth.token-use-cookie-path`、`easy4j.sauth.token-use-cookie-same-site` | 域名、路径（默认 `/`）、SameSite（默认 `Lax`） |

## 缓存与存储

| 配置键 | 用途与默认值 |
| --- | --- |
| `easy4j.redis-enable`、`easy4j.redis-server-url` | Redis 配置转换默认关闭。地址支持 `host:port@用户:密码` |
| `easy4j.redis-connection-type` | `Single`（默认）、`Sentinel` 或 `Cluster` |
| `easy4j.redis-min-ide-size`、`easy4j.redis-connection-pool-size` | 最小空闲连接数 30，连接池上限 500 |
| `easy4j.elasticsearch-url` | Elasticsearch HTTP 节点，可追加 `@用户名:密码` |
| `easy4j.storage.url`、`locations`、`stores`、`default-store` | [文件存储](ej-modules/ej-storage/README.md) 的单实例、多实例简写、分项参数与默认实例名，默认无实例 |
| `easy4j.storage.metadata-enabled`、`redirect-seconds` | 有主库和 Spring JDBC 时默认登记元信息，云端签名默认 300 秒 |
| `easy4j.minio-url`、`easy4j.minio-access-key`、`easy4j.minio-secret-key` | 需引入 `io.github.lbk-ones:ej-storage:3.0.4`。端点及密钥支持 `端点@访问键:密钥` |

## Seata、网关与 Sentinel

| 配置键 | 用途与默认值 |
| --- | --- |
| `easy4j.seata-enable` | 启用 Seata，需引入相应事务模块 |
| `seata.tx-service-group`、`seata.registry.type` | 事务组和注册中心类型，使用 Nacos 时填 `nacos` |
| `seata.registry.nacos.server-addr`、`seata.registry.nacos.group`、`easy4j.seata-nacos-cluster` | Nacos 地址、分组和集群。地址默认复用公共设置，集群与事务组映射对应 |
| `easy4j.seata-tx-log` | 整合事务日志到 Logback，默认关闭 |
| `easy4j.sca-gateway-flow-qps` | Spring Cloud Gateway 的 QPS 限制 |
| `easy4j.sentinel-dashboard-enable`、`easy4j.sentinel-dashboard-url` | 控制台开关与地址（如 `localhost:8080`），默认关闭 |
| `easy4j.sentinel-flow-count`、`easy4j.sentinel-flow-grade-type` | 非 SCA 流控阈值与模式。`1` 按 QPS，`0` 按线程数 |
| `easy4j.sentinel-degrade-count`、`easy4j.sentinel-degrade-grade-type` | 非 SCA 熔断阈值与模式。`0` 平均响应时间，`1` 异常比例，`2` 异常次数 |
| `easy4j.sentinel-degrade-time`、`easy4j.sentinel-runtime-port` | 非 SCA 熔断时长（秒）与本地通信端口 |

## 日志、监控与任务

| 配置键 | 用途与默认值 |
| --- | --- |
| `easy4j.simple-link-tracking`、`easy4j.print-request-log` | 单服务链路追踪、简单请求日志，默认均关闭 |
| `easy4j.db-request-log-enable` | `@RequestLog` 数据库日志，默认开启 |
| `easy4j.enable-print-sys-db-sql` | 系统 SQL 日志，默认开启 |
| `easy4j.log-path` | 日志目录，默认工作目录下的 `logs` |
| `easy4j.admin-server-url` | 配置后启用 Spring Boot Admin 客户端 |
| `easy4j.metrics-enable` | 指标采集，默认开启 |
| `easy4j.schedule.print-log` | 任务全局日志，默认开启 |
| `easy4j.schedule.restart-check-delete` | 重启时清理已移除任务的定义和触发器，默认开启 |
| `easy4j.xxl-job-enable`、`easy4j.xxl-job-admin-url` | XXL-JOB 开关及调度中心地址，可追加 `@令牌` |
| `easy4j.xxl-job-access-token` | 访问令牌，默认 `default_token`，部署时请替换 |
