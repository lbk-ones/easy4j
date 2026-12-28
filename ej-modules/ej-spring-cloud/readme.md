# Easy4j Spring Cloud 模块

保留应用现有 Starter 和启动类。以下示例用 `application.properties`，凭据由环境变量提供。Nacos 配置中心从 SCA 与[独立客户端](#独立-nacos-配置客户端)中选一个。

| 模块 | 主要功能 |
| --- | --- |
| `ej-spring-cloud-config-nacos` | 通过 Spring Cloud Alibaba 从 Nacos 加载远程配置，在启动时转换远程 Easy4j 配置项。 |
| `ej-spring-cloud-registry-nacos` | Nacos 服务注册和发现，提供 `NamingServerInvoker`，同时引入 Easy4j OpenFeign。 |
| `ej-spring-cloud-pure-nacos` | 直接使用 Nacos SDK 加载和监听配置，适用于希望保持现有 Spring Cloud 版本的应用。 |
| `ej-spring-cloud-openfeign` | 声明式 HTTP 调用、Apache HttpClient 5、Easy4j 请求头透传和 Feign 降级工厂支持。 |
| `ej-spring-cloud-sentinel` | Alibaba Sentinel 的 Web 流控、资源保护及 Feign 流控与降级集成。 |
| `ej-spring-cloud-seata` | Seata 分布式事务集成，支持配置 AT 数据源代理，并提供 TCC 辅助类和防悬挂表脚本。 |
| `ej-spring-cloud-gateway` | 基于 WebFlux 的 Spring Cloud Gateway 集成，提供 Sentinel 流控、跨域和网关异常处理。 |

## 网关错误响应

Boot 4.2.0 未匹配路由时默认返回 HTTP 200、`code=A00061`、`message=404 NOT_FOUND`，调用方须检查业务码。保留上游显式状态和公开提示。框架与上游异常只返回标准说明，`errorInfo`、`data` 为空。已提交的响应不改写，原异常继续传递。Sentinel 单独处理限流与熔断。

## Nacos 配置中心

SCA Nacos Client `3.1.1` 对接 Server 3.x，2.x 见 [ej-config](../ej-config/README.md)。先按命名空间 ID 和分组发布下列两个 Data ID。`easy4j.data-ids` 按逗号分隔，生成 [spring.config.import](https://sca.aliyun.com/en/docs/2025.x/user-guide/nacos/advanced-guide/)。

```properties
easy4j.server-name=order-service
easy4j.enable-sca=true
easy4j.nacos-url=nacos.example.com:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=public
easy4j.nacos-group=APP_GROUP
easy4j.data-ids=common.properties?group=COMMON_GROUP,order-service.properties
```

本地引导配置中，`easy4j.nacos-config-enable` 控制订阅，`easy4j.nacos-discovery-enable` 控制发现。两者独立，缺省沿用 Spring Cloud，修改后重启。

- 配置中心使用独立地址、凭据或命名空间时，设置对应的 `easy4j.nacos-config-url`、`easy4j.nacos-config-username`、`easy4j.nacos-config-password` 或 `easy4j.nacos-config-namespace`。命名空间填写 ID。
- Data ID 按实际文件名和后缀填写。分组优先级为 `?group=...`、`easy4j.nacos-group`、`DEFAULT_GROUP`。启动时沿用可选导入。刷新时读取或解析失败会中止本轮更新，删除普通业务配置后仍可回退到本地值。
- 配置推送会更新当前应用的属性与订阅。默认的 `spring.cloud.refresh.never-refreshable` 包含 `com.zaxxer.hikari.HikariDataSource` 和 `com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceWrapper`，防止运行中的连接池被重置。应用配置优先，自定义列表时请保留正在使用的连接池类型。
- 默认的 Spring Cloud Config Data 刷新器在所有环境处理器通过后合并属性源。同步重绑定和刷新作用域处理成功后，`ConfigCenterFactory` 按合并后的 Properties 或 YAML 配置更新订阅。关闭自动刷新时，按键订阅也不会单独接收推送。
- 同步刷新失败时恢复上一版属性源，不向按键订阅者发送失败配置。同步事件监听器可以读到合并中的值，已执行的业务操作无法自动撤销。自定义刷新器需自行处理回滚。
- 推送刷新失败时，日志记录 Data ID、分组和异常。客户端确认本次通知，避免反复重建环境。修正后发布新内容即可触发下一次刷新，也可以手动刷新并检查异常。虚拟机错误和线程终止仍向上抛出。
- 同时使用 Knife4j Nacos 文档聚合时，聚合目录和对应属性源沿用启动配置。建议将业务配置和聚合配置分开存放，避免删除远端业务键时回退到聚合属性源的启动值。
- 启动调试日志仅记录属性源名称与条目数。

### 同一份配置中同时修改启动字段和业务字段

通过 `easy4j.data-ids` 导入的文档在刷新时逐键处理。启动字段的新增、修改和删除只在重启后生效，即使删除整份文档，Spring 环境和 `ConfigCenterFactory` 也会各自保留之前的值，不触发这些键的订阅回调。其余字段仍按正常规则校验和刷新。可刷新字段校验失败或 YAML 语法错误会中止整次更新。

| 本次推送 | 热刷新结果 | 按键回调 |
| --- | --- | --- |
| `spring.datasource.druid.max-active` 从 200 改为 300 | 保留 200 | 无 |
| `spring.quartz.jdbc.initialize-schema` 从 never 改为 embedded | 保留 never | 无 |
| `orders.banner` 从 first 改为 second | 更新为 second | 收到 second |

完整范围由 [EnvironmentRefreshPolicy.isStartupOnly](../ej-base/src/main/java/io/github/lbkones/base/starter/env/EnvironmentRefreshPolicy.java) 定义。包括主库和动态库、连接池、H2、Quartz 建表和存储、Nacos 连接与订阅、Seata 注册与事务组、Knife4j 聚合、Logback 启动设置等。匹配完整配置段和子项，`spring.datasource-extra.*`、`logging.level.*` 等仍可刷新。启动字段中引用业务键时，Spring 沿用原解析结果，订阅中心保留原始表达式。

## Nacos 注册中心

复用上述连接。以下配置指定注册分组，并允许 Windows、macOS 注册。

```properties
easy4j.nacos-discovery-group=SERVICE_GROUP
easy4j.force-register-to-registry=true
```

- 注册中心使用独立地址、凭据或命名空间时，设置对应的 `easy4j.nacos-discovery-url`、`easy4j.nacos-discovery-username`、`easy4j.nacos-discovery-password` 或 `easy4j.nacos-discovery-namespace`。未指定注册分组时沿用 `easy4j.nacos-group`。
- `easy4j.force-register-to-registry` 默认关闭，SCA 配置转换时会跳过非 Linux 环境的自动注册。只消费服务时可用 `spring.cloud.nacos.discovery.register-enabled=false`。同时关闭注册与发现时使用 `easy4j.nacos-discovery-enable=false`。

## 独立 Nacos 配置客户端

`ej-spring-cloud-pure-nacos` 直接使用 Nacos Client `3.2.2`。主启动类添加 `@EnableNacosConfigCenter`（`io.github.lbkones.scpurenacos`）。先发布 `order-service.properties` 和 `common.properties`。地址、用户名、密码、命名空间和分组均必填。

优先用 `spring.cloud.nacos.config.server-addr`，缺省支持 `easy4j.nacos-config-url`。下列地址简写由独立适配器解析。Easy4j 引导时可用 `easy4j.nacos-config-enable` 控制订阅。

```properties
spring.application.name=order-service
spring.cloud.nacos.server-addr=nacos.example.com:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
spring.cloud.nacos.config.enabled=true
spring.cloud.nacos.config.namespace=public
spring.cloud.nacos.config.group=APP_GROUP
spring.cloud.nacos.config.file-extension=properties
spring.cloud.nacos.config.shared-configs[0].data-id=common.properties
spring.cloud.nacos.config.shared-configs[0].group=COMMON_GROUP
spring.cloud.nacos.config.shared-configs[0].refresh=true
spring.cloud.refresh.enabled=true
```

远程配置进入 Spring Environment。主配置监听跟随 `spring.cloud.refresh.enabled`，共享配置单独设 `refresh`。引入 `spring-cloud-context` 且 `RefreshScope` 可用时，推送可刷新 `@RefreshScope` Bean。用 `@EnableNacosConfigCenter(dataIdPrefix = "...", dataIdSuffix = "...")` 调整命名。

只使用共享配置时，可在本地设置 `spring.cloud.nacos.config.startup-retry-timeout=0` 跳过启动补读，已开启的监听仍然生效。默认补读窗口为 `15s`，详见[并发启动说明](ej-spring-cloud-pure-nacos/readme.md#发布配置后并发启动)。

## OpenFeign

在扫描范围内声明 `@FeignClient(name = "inventory-service")`。下例固定 URL 并覆盖默认读取超时。

```properties
spring.cloud.openfeign.client.config.default.connect-timeout=2000
spring.cloud.openfeign.client.config.default.read-timeout=5000
spring.cloud.openfeign.client.config.inventory-service.url=${INVENTORY_BASE_URL:http://localhost:8081}
spring.cloud.openfeign.client.config.inventory-service.read-timeout=8000
```

- 超时单位为毫秒。`default` 对所有客户端生效，同名客户端可覆盖。显式设置 `contextId` 时用该 ID 匹配客户端配置。
- 按服务名调用时，接入注册中心，并省略配置项和 `@FeignClient` 注解中的固定 URL。Feign 使用服务名查询实例并负载均衡。 [Spring Cloud OpenFeign 使用说明](https://docs.spring.io/spring-cloud-openfeign/reference/spring-cloud-openfeign.html)
- Easy4j 默认提供请求拦截器，将当前上下文中已有的追踪 ID、访问令牌和租户等信息带给下游。同步请求注入 `@Qualifier("easy4jRestClient") RestClient client`，与 Feign 复用 HC5。发送 JSON 使用 `client.post().uri(url).contentType(MediaType.APPLICATION_JSON).body(order).retrieve().body(Order.class)`，Jackson 3 按 Easy4j 格式处理大整数和日期。`NamingServerInvoker` 通过构造器接收 `RestClient`，通用调用用 `exe(request)`。需要业务降级时，在 `@FeignClient` 上声明 `fallback` 或 `fallbackFactory`，并启用相应的熔断集成。

- 缓存刷新等小响应广播使用 `@FeignClient(name = "orders", configuration = BroadcastFeign.class)`。每个实例请求一次，等所有调用结束后返回首个成功读取的 2xx 结果。无实例或全部失败时返回 500。复用 HC5，响应在工作线程内释放，广播线程池随 Feign 子容器关闭。

## Alibaba Sentinel 流控和降级

默认拦截 MVC。检测到 Easy4j OpenFeign 时补充 Feign Sentinel 与 CircuitBreaker 开关。仅连接 Dashboard 时添加下列配置。

```properties
easy4j.sentinel-dashboard-enable=true
easy4j.sentinel-dashboard-url=sentinel.example.com:8080
easy4j.sentinel-runtime-port=8719
```

`sentinel-runtime-port` 是应用侧端口。
- 在当前 SCA 版本下，MVC 默认使用请求路径作为资源名，如 `/api/orders`。为 `@SentinelResource("createOrder")` 配规则时，资源名使用 `createOrder`。实际限流和降级阈值由规则定义。
- 需要在应用启动时立即初始化 Dashboard 客户端时，当前集成可通过原生配置 `spring.cloud.sentinel.eager=true` 开启。
- 启用 Nacos 配置中心且类路径中包含 Sentinel 的 Nacos 数据源时，模块复用前面的 Nacos 配置中心地址、命名空间、分组和凭据读取 `sentinel-flow-rules` 和 `sentinel-degrade-rules`。在 Nacos 中分别发布 JSON 格式的流控和降级规则。 [Sentinel 数据源说明](https://sca.aliyun.com/en/docs/2025.x/user-guide/sentinel/advanced-guide/)

## Seata 分布式事务

Boot 4.2.0 的 `sca-spring-boot-starter` 不再传递 `ej-spring-cloud-seata`。调用方和提供方均须显式引入该模块，由 `ej-seata-boot` 在 Seata 2.5.0 首次读取前登记配置。参见 [AT 提交与回滚](../../docs/boot42/seata-at/README.md)。

用 `@GlobalTransactional` 标记事务入口，TCC 可用 `BaseTccAction`。`easy4j.seata-registry-type` 选 `file` 直连或 `nacos` 发现。原生 `seata.*` 优先，默认事务组为 `default_tx_group`。

### 直连 Seata Server

```properties
easy4j.seata-enable=true
easy4j.seata-tx-group=order_tx_group
easy4j.seata-registry-type=file
easy4j.seata-tc-url=${SEATA_TC:seata.example.com:8091}
seata.enable-auto-data-source-proxy=true
seata.data-source-proxy-mode=AT
seata.client.undo.log-table=undo_log
```

`easy4j.seata-tc-url` 对应 `seata.service.grouplist.<当前集群>`。配置 `seata.service.vgroup-mapping.order_tx_group=blue` 后，直连地址属于 `blue`。多集群按名称配置，多个节点用逗号分隔。

```yaml
easy4j:
  seata-grouplist:
    blue: "tc1:8091,tc2:8091"
    green: "tc3:8091"
```

同一集群依次优先使用原生地址、具名简写和当前事务组的直连简写。启用 Nacos 注册时不派生这些直连地址。更换事务组、集群或已连接的 TC 时重启应用，以便 Seata 重建连接。

AT 模式需要 Seata 数据源代理，并在参与 AT 事务的业务数据库中准备 `undo_log` 表。模块默认关闭自动代理，默认回滚表名为 `UNDO_LOG`。区分大小写的数据库需按实际表名配置。仅使用 TCC 时可以保持关闭。使用 TCC Fence 时，本模块配置的表名是 `sys_tcc_fence_log`，脚本随模块放在 `fence/` 下。 [Apache Seata 参数说明](https://seata.apache.org/docs/v2.4/user/configurations/)

### 通过 Nacos 发现 Seata Server

复用 Nacos 地址、凭据、命名空间与分组，默认查找 `seata-server` 的 `default` 集群。`easy4j.seata-nacos-url=tc:8848@seata:${TC_PASSWORD}` 可单独指定连接。`easy4j.seata-nacos-cluster` 必须与事务组映射一致。

```properties
easy4j.seata-enable=true
#可选 easy4j.seata-nacos-cluster=default
#可选 seata.tx-service-group=order_tx_group
#可选 seata.service.vgroup-mapping.order_tx_group=default
seata.registry.type=nacos
seata.enable-auto-data-source-proxy=true
seata.data-source-proxy-mode=AT
seata.client.undo.log-table=undo_log
```

TC 在独立的 Nacos 分组时，使用 `easy4j.seata-nacos-group` 或原生 `seata.registry.nacos.group`。原生 `seata.registry.nacos.server-addr` 独立管理凭据，服务名可用 `seata.registry.nacos.application` 覆盖。与应用共用分组且服务名为 `seata-server` 时，使用上面的配置即可。

## Config,Registry,OpenFeign,Sentinel,Seata,Redis 一起使用

在 `ej-spring-boot-starter` 上组合 `ej-spring-cloud-config-nacos`、`ej-spring-cloud-registry-nacos`、`ej-spring-cloud-openfeign`、`ej-spring-cloud-sentinel` 和 `ej-spring-cloud-seata`。构件组为 `io.github.lbk-ones`，版本统一为 `${easy4j.version}`。

保留本地 Nacos 连接和注册设置，按环境指定 `easy4j.data-ids=common.properties?group=COMMON_GROUP,order-service-${ENV}.properties`。将上文 OpenFeign、Sentinel、Seata 配置和下列 Redis Sentinel 连接放入应用 Data ID。

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Sentinel
easy4j.redis-server-url=sentinel-1:26379,sentinel-2:26379,sentinel-3:26379@mymaster:${REDIS_PASSWORD}
easy4j.redis-sentinel-password=${SENTINEL_PASSWORD}
```
