# Easy4j Spring Cloud 模块

本文以已有 Easy4j 应用为例，沿用项目的 Starter 和启动类。示例优先使用 `easy4j.*`，只有当前集成未映射的配置才使用组件原生键。`ej-spring-cloud-pure-nacos` 的接入方式见[独立 Nacos 配置客户端](#独立-nacos-配置客户端)。

每组示例任选一种格式，放入应用的 `application.properties` 或 `application.yml`。组合配置时，将 YAML 中同名的根节点合并。`${NACOS_USERNAME}` 等占位符由应用启动环境提供。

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

Spring Boot 4.2.0 分支沿用统一的业务响应。未匹配路由时，网关默认返回 HTTP 200，正文中 `code` 为 `A00061`，`message` 为 `404 NOT_FOUND`。调用方需要检查业务码。上游已明确写出的状态不会被该处理器重置。

网关保留公开的业务提示。框架和上游异常仅返回标准状态说明，`errorInfo` 与 `data` 为空，异常原因和堆栈不传给客户端。已提交的响应不再改写，原始异常继续向上传递。Sentinel 的限流和熔断响应仍由专用处理器生成。

## Nacos 配置中心

以下为 Easy4j 应用连接 Nacos 的基础配置。示例中的 `easy4j.nacos-*` 可供配置中心、注册中心及 Seata 复用。本仓库解析到的 Spring Cloud Alibaba Nacos 客户端是 `3.1.1`，此接法以 Nacos Server 3.x 为目标。启动应用前，在对应的 Nacos 命名空间和分组发布示例中的 Data ID。对接 Nacos 2.x 时参见 [ej-config](../ej-config/README.md)。

本仓版本支持在本地引导配置中用 `easy4j.nacos-config-enable` 控制订阅、`easy4j.nacos-discovery-enable` 控制发现。两个开关相互独立，未配置时沿用 Spring Cloud 原生配置和默认行为。启动后调整开关需要重启。

模块根据 `easy4j.data-ids` 生成 `spring.config.import` 条目。多个 Data ID 用逗号分隔，每项可以用 `?group=分组名` 指定分组。下面会从 `COMMON_GROUP` 读取 `common.properties`，从 `APP_GROUP` 读取 `order-service.properties`。Properties 中查询参数的 `=` 可以直接写在值内。 [Spring Cloud Alibaba 配置导入说明](https://sca.aliyun.com/en/docs/2025.x/user-guide/nacos/advanced-guide/)

### application.properties

```properties
easy4j.server-name=order-service
easy4j.enable-sca=true
easy4j.nacos-url=nacos.example.com:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=public
easy4j.nacos-group=APP_GROUP
easy4j.data-ids=common.properties?group=COMMON_GROUP,order-service.properties
```

### application.yml

```yaml
easy4j:
  server-name: order-service
  enable-sca: true
  nacos-url: "nacos.example.com:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}"
  nacos-namespace: public
  nacos-group: APP_GROUP
  data-ids: "common.properties?group=COMMON_GROUP,order-service.properties"
```

- 配置中心使用独立地址、凭据或命名空间时，设置对应的 `easy4j.nacos-config-url`、`easy4j.nacos-config-username`、`easy4j.nacos-config-password` 或 `easy4j.nacos-config-namespace`。命名空间填写 ID。
- 未单独指定分组的 Data ID 当前优先使用 `easy4j.nacos-group`，默认 `DEFAULT_GROUP`。配置中心和注册中心使用不同分组时，可给 Data ID 显式加 `?group=...`。
- 示例中的 Properties 和 YAML 是本地配置格式。远程 Data ID 按实际文件名和后缀填写。模块额外的 `ConfigCenterFactory` 变更监听按 Properties 解析内容。
- 配置推送会更新当前应用的属性与订阅。默认的 `spring.cloud.refresh.never-refreshable` 包含 `com.zaxxer.hikari.HikariDataSource` 和 `com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceWrapper`，防止运行中的连接池被重置。应用配置优先，自定义列表时请保留正在使用的连接池类型。
- 配置刷新日志记录 Data ID 和分组。启动调试日志仅记录属性源名称与条目数。

## Nacos 注册中心

应用沿用上一节的服务名、Nacos 地址、凭据和 Data ID，即可使用注册和发现。以下配置追加到上一节，示例将服务注册到 `SERVICE_GROUP`，并允许在 Windows 或 macOS 上注册。

### application.properties

```properties
easy4j.nacos-discovery-group=SERVICE_GROUP
easy4j.force-register-to-registry=true
```

### application.yml

```yaml
easy4j:
  nacos-discovery-group: SERVICE_GROUP
  force-register-to-registry: true
```

- 注册中心使用独立地址、凭据或命名空间时，设置对应的 `easy4j.nacos-discovery-url`、`easy4j.nacos-discovery-username`、`easy4j.nacos-discovery-password` 或 `easy4j.nacos-discovery-namespace`。未指定注册分组时沿用 `easy4j.nacos-group`。
- `easy4j.force-register-to-registry` 默认关闭，SCA 配置转换时会跳过非 Linux 环境的自动注册。只消费服务时可用 `spring.cloud.nacos.discovery.register-enabled=false`。同时关闭注册与发现时使用 `easy4j.nacos-discovery-enable=false`。

## 独立 Nacos 配置客户端

引入 `ej-spring-cloud-pure-nacos`，在调用 `SpringApplication.run(...)` 的主启动类上加 `io.github.lbkones.nacos.pure.EnableNacosConfigCenter`。本仓库该模块直接依赖 Nacos Client `3.2.2`。应用的配置中心在此模块和 `ej-spring-cloud-config-nacos` 中选一种。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-cloud-pure-nacos</artifactId>
    <version>${easy4j.version}</version>
</dependency>
```

将 `${easy4j.version}` 替换为项目使用的 Easy4j 版本，或在 Maven 中定义同名属性。

此模式读取标准 `spring.cloud.nacos.*` 配置。在使用 Easy4j 引导的项目中可以用 `easy4j.nacos-config-enable` 控制订阅。独立适配器优先读 `spring.cloud.nacos.config.server-addr`，缺省时支持 `easy4j.nacos-config-url`。下面的地址简写由 `ej-spring-cloud-pure-nacos` 解析。其他客户端直接读取原生键时使用各自要求的格式。下面按应用名和后缀加载 `order-service.properties`，并通过 `shared-configs` 加载 `common.properties`。启动时先在 Nacos 创建这两个 Data ID。当前实现要求地址、用户名、密码、命名空间和分组非空。

### application.properties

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

### application.yml

```yaml
spring:
  application:
    name: order-service
  cloud:
    nacos:
      server-addr: "nacos.example.com:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}"
      config:
        enabled: true
        namespace: public
        group: APP_GROUP
        file-extension: properties
        shared-configs:
          - data-id: common.properties
            group: COMMON_GROUP
            refresh: true
    refresh:
      enabled: true
```

模块把远程数据加入 Spring Environment，并按 Data ID 启用监听。应用具备 `spring-cloud-context` 和可用的 `RefreshScope` 时，配置变更可通知 Spring Cloud 并刷新 `@RefreshScope` Bean。主配置的监听默认读取 `spring.cloud.refresh.enabled`，共享配置可用自己的 `refresh` 开关。命名加前缀或后缀时可设置 `@EnableNacosConfigCenter(dataIdPrefix = "...", dataIdSuffix = "...")`。

## OpenFeign

Easy4j 应用可以直接声明 `@FeignClient`，接口放在已有的 Feign 扫描范围内。模块默认配置 HC5 和请求头透传。以下示例为 `@FeignClient(name = "inventory-service")` 设置固定 URL 和调用超时，这些选项通过 OpenFeign 原生配置项调整。

### application.properties

```properties
spring.cloud.openfeign.client.config.default.connect-timeout=2000
spring.cloud.openfeign.client.config.default.read-timeout=5000
spring.cloud.openfeign.client.config.inventory-service.url=${INVENTORY_BASE_URL:http://localhost:8081}
spring.cloud.openfeign.client.config.inventory-service.read-timeout=8000
```

### application.yml

```yaml
spring:
  cloud:
    openfeign:
      client:
        config:
          default:
            connect-timeout: 2000
            read-timeout: 5000
          inventory-service:
            url: "${INVENTORY_BASE_URL:http://localhost:8081}"
            read-timeout: 8000
```

- 超时单位为毫秒。`default` 对所有客户端生效，同名客户端可覆盖。显式设置 `contextId` 时用该 ID 匹配客户端配置。
- 按服务名调用时，接入注册中心，并省略配置项和 `@FeignClient` 注解中的固定 URL。Feign 使用服务名查询实例并负载均衡。 [Spring Cloud OpenFeign 使用说明](https://docs.spring.io/spring-cloud-openfeign/reference/spring-cloud-openfeign.html)
- Easy4j 默认提供请求拦截器，将当前上下文中已有的追踪 ID、访问令牌和租户等信息带给下游。模块也提供共用 HC5 的 `RestTemplate`。跨版本交换 JSON 时请显式设置 `Content-Type: application/json`。默认转换器沿用 Easy4j 的大整数和日期格式。需要业务降级时，在 `@FeignClient` 上声明 `fallback` 或 `fallbackFactory`，并启用相应的熔断集成。

## Alibaba Sentinel 流控和降级

Easy4j 的 Sentinel 集成支持 MVC 请求流控、`@SentinelResource` 资源保护和 OpenFeign 调用保护。MVC 拦截默认启用，检测到 Easy4j OpenFeign 时会补充 Feign Sentinel 与 CircuitBreaker 开关。以下示例开启 Sentinel Dashboard。

### application.properties

```properties
easy4j.sentinel-dashboard-enable=true
easy4j.sentinel-dashboard-url=sentinel.example.com:8080
easy4j.sentinel-runtime-port=8719
```

### application.yml

```yaml
easy4j:
  sentinel-dashboard-enable: true
  sentinel-dashboard-url: "sentinel.example.com:8080"
  sentinel-runtime-port: 8719
```

- `sentinel-runtime-port` 是应用侧 Sentinel 客户端端口，Dashboard 地址使用 `sentinel-dashboard-url`。无需连接控制台时可省略三个 `easy4j.sentinel-*` 项。
- 在当前 SCA 版本下，MVC 默认使用请求路径作为资源名，如 `/api/orders`。为 `@SentinelResource("createOrder")` 配规则时，资源名使用 `createOrder`。实际限流和降级阈值由规则定义。
- 需要在应用启动时立即初始化 Dashboard 客户端时，当前集成可通过原生配置 `spring.cloud.sentinel.eager=true` 开启。
- 启用 Nacos 配置中心且类路径中包含 Sentinel 的 Nacos 数据源时，模块复用前面的 Nacos 配置中心地址、命名空间、分组和凭据读取 `sentinel-flow-rules` 和 `sentinel-degrade-rules`。在 Nacos 中分别发布 JSON 格式的流控和降级规则。 [Sentinel 数据源说明](https://sca.aliyun.com/en/docs/2025.x/user-guide/sentinel/advanced-guide/)

## Seata 分布式事务

> Spring Boot 4.2.0 分支的 `sca-spring-boot-starter` 不再传递 `ej-spring-cloud-seata`。以下配置适用于显式依赖该模块的应用。该模块传递引入 `ej-seata-boot`，在 Seata 2.5.0 第一次读取配置前完成属性登记。已验证关闭事务启动、OpenFeign 跨服务 XID 传播及 [AT 提交与回滚](../../docs/boot42/seata-at/README.md)。

使用 `easy4j.seata-enable=true` 启用分布式事务。事务入口可使用 `@GlobalTransactional`，TCC 实现可使用模块提供的 `BaseTccAction`。以下两种接法任选一种，合并到应用的现有配置中。

设置 `easy4j.seata-registry-type=nacos` 时，Easy4j 为 Seata 提供 Nacos 连接默认值。直连使用 `file`。原生 `seata.*` 配置优先，未指定事务组时使用 `default_tx_group`。

### 直连 Seata Server

以下示例用 AT 模式直连 `seata.example.com:8091`。

#### application.properties

```properties
easy4j.seata-enable=true
easy4j.seata-tx-group=order_tx_group
easy4j.seata-registry-type=file
easy4j.seata-tc-url=${SEATA_TC:seata.example.com:8091}
seata.enable-auto-data-source-proxy=true
seata.data-source-proxy-mode=AT
seata.client.undo.log-table=undo_log
```

#### application.yml

```yaml
easy4j:
  seata-enable: true
  seata-tx-group: order_tx_group
  seata-registry-type: file
  seata-tc-url: "${SEATA_TC:seata.example.com:8091}"
seata:
  enable-auto-data-source-proxy: true
  data-source-proxy-mode: AT
  client:
    undo:
      log-table: undo_log
```

`easy4j.seata-tc-url` 对应 `seata.service.grouplist.<当前集群>`。例如 `seata.service.vgroup-mapping.order_tx_group=blue` 时，地址属于 `blue`，多个节点用逗号分隔。也可以按集群分别设置地址。下面的 YAML 与 `easy4j.seata-grouplist.blue=tc1:8091,tc2:8091`、`easy4j.seata-grouplist.green=tc3:8091` 等价。

```yaml
easy4j:
  seata-grouplist:
    blue: "tc1:8091,tc2:8091"
    green: "tc3:8091"
```

同一集群依次优先使用原生地址、具名简写和当前事务组的直连简写。启用 Nacos 注册时不派生这些直连地址。更换事务组、集群或已连接的 TC 时重启应用，以便 Seata 重建连接。

AT 模式需要 Seata 数据源代理，并在参与 AT 事务的业务数据库中准备 `undo_log` 表。模块默认关闭自动代理，默认回滚表名为 `UNDO_LOG`。区分大小写的数据库需按实际表名配置。仅使用 TCC 时可以保持关闭。使用 TCC Fence 时，本模块配置的表名是 `sys_tcc_fence_log`，脚本随模块放在 `fence/` 下。 [Apache Seata 参数说明](https://seata.apache.org/docs/v2.4/user/configurations/)

### 通过 Nacos 发现 Seata Server

将以下片段与前面的 Easy4j Nacos 基础配置合并。Seata 可通过 `easy4j.seata-nacos-url=tc:8848@seata:${TC_PASSWORD}` 指定独立连接。默认复用 `easy4j.nacos-url` 中的地址和凭据、`easy4j.nacos-namespace` 和 `easy4j.nacos-group`，查找注册名为 `seata-server`、集群为 `default` 的 TC。应用可用 `easy4j.seata-nacos-cluster` 指定 TC 集群，事务组映射的值须与之对应。

#### application.properties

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

#### application.yml

```yaml
easy4j:
  seata-enable: true
  seata-nacos-cluster: default
seata:
  registry:
    type: nacos
    nacos:
      application: seata-server
#  tx-service-group: order_tx_group
#  service:
#    vgroup-mapping:
#      order_tx_group: default
  enable-auto-data-source-proxy: true
  data-source-proxy-mode: AT
  client:
    undo:
      log-table: undo_log
```

TC 在独立的 Nacos 分组时，使用 `easy4j.seata-nacos-group` 或原生 `seata.registry.nacos.group`。原生 `seata.registry.nacos.server-addr` 独立管理凭据，服务名可用 `seata.registry.nacos.application` 覆盖。与应用共用分组且服务名为 `seata-server` 时，使用上面的配置即可。


## Config,Registry,OpenFeign,Sentinel,Seata,Redis 一起使用
> 引入6个依赖
```pom

<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-boot-starter</artifactId>
    <version>${easy4j.version}</version>
</dependency>

<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-cloud-config-nacos</artifactId>
    <version>${easy4j.version}</version>
</dependency>

<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-cloud-openfeign</artifactId>
    <version>${easy4j.version}</version>
</dependency>

<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-cloud-registry-nacos</artifactId>
    <version>${easy4j.version}</version>
</dependency>

<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-cloud-seata</artifactId>
    <version>${easy4j.version}</version>
</dependency>

<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-cloud-sentinel</artifactId>
    <version>${easy4j.version}</version>
</dependency>

```

> 配置文件示例
```properties
easy4j.server-name=order-service
easy4j.nacos-url=nacos.example.com:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=public
easy4j.nacos-group=order-service
easy4j.data-ids=common.properties?group=COMMON_GROUP,order-service-${ENV}.properties
easy4j.nacos-discovery-group=DEFAULT_GROUP
#可选 easy4j.enable-sca=true
#可选 easy4j.force-register-to-registry=true

#----------------下面的可以直接放到nacos  order-service-${ENV}.properties 的配置中心去 
spring.cloud.openfeign.client.config.default.connect-timeout=2000
spring.cloud.openfeign.client.config.default.read-timeout=5000
spring.cloud.openfeign.client.config.inventory-service.url=${INVENTORY_BASE_URL:http://localhost:8081}
spring.cloud.openfeign.client.config.inventory-service.read-timeout=8000


# 是否连接到Sentinel控制台
easy4j.sentinel-dashboard-enable=true
easy4j.sentinel-dashboard-url=sentinel.example.com:8080
easy4j.sentinel-runtime-port=8719

#是否使用seata tc的默认服务名称为 seata-server，不一样则指定 seata.registry.nacos.application
easy4j.seata-enable=true
#可选 easy4j.seata-nacos-cluster=default
#可选 seata.tx-service-group=order_tx_group
#可选 seata.service.vgroup-mapping.order_tx_group=default
seata.registry.type=nacos
seata.enable-auto-data-source-proxy=true
seata.data-source-proxy-mode=AT

# redis sentinel集群
easy4j.redis-enable=true
easy4j.redis-connection-type=Sentinel
easy4j.redis-server-url=sentinel-1:26379,sentinel-2:26379,sentinel-3:26379@mymaster:${REDIS_PASSWORD}
easy4j.redis-sentinel-password=${SENTINEL_PASSWORD}


```
