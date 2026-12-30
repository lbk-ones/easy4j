# 配置

- 应用配置沿用已有前缀、类型绑定和来源。`easy4j.*` 的定义、默认值和别名查对应版本 `EjSysProperties`、子对象和启动逻辑。
- 核对 Profile、导入、本地和远程优先级及读取时点。运行时用类型化 Bean，启动早期用当前 `Environment` 或框架绑定入口。
- 配置改动测试实际绑定、缺省值和文件或环境覆盖，涉及配置中心时确认是否支持运行时刷新。密钥和凭证使用应用已配置的秘密来源。
- Servlet 应用使用 `ej-webmvc` 时，`easy4j.default-i18n` 默认值为 `zh_CN`。应用模板默认只维护 `zh_CN`、`en_US` 两套文案，语言选择和资源文件见[中英文国际化](application.md#中英文国际化)。

请求中需要读取刷新后的配置时，先核对目标 `ej-base` 是否提供[按模块读取的入口](../../../../ej-modules/ej-base/readme.md#按模块读取运行时配置)（3.0.3 起提供）。当前应用可以调用 `Easy4j.getSauthProperties()`、`Easy4j.getConsoleProperties()` 或 `EjLogProperties.current()`。多应用共用 JVM 时，认证可以显式调用 `Easy4j.getSauthPropertiesFromEnv(env)`。只在本次操作中复用读取结果，后续操作从所属应用的环境重新读取。启动时决定的 Bean 注册、路由和会话存储类型仍遵循各模块的初始化时机。

`@Easy4jSchedule(allowConcurrent = false)` 串行触发同一 Quartz `JobKey`，适用于单节点及共享 JDBC JobStore 的同名集群。默认 `true` 沿用 Quartz 策略。持久化任务通过默认 `restartRefresh` 在重启时同步。

在提供分片能力的参考源码中，注解和动态处理器的 `shardCount` 默认 1，最多 16,777,216。动态处理器可设 `JobInfo.setAllowConcurrent(false)` 串行执行同键批次。中心的 `easy4j.schedule.shard-max-in-flight` 默认 128，`shard-retry-limit` 默认 3，`shard-retry-delay-millis` 默认 100，`shard-failure-threshold` 默认 32，`shard-history-sample` 默认 1。后四项也使用 `easy4j.schedule.` 前缀。请按目标构件确认支持的上限和配置，参见[分片调度与单片补跑](../../job/SKILL.md#分片调度与单片补跑)。

调度分发由 `easy4j.schedule` 配置，默认角色为 `CENTER`。固定间隔任务的 `delay` 只延迟首次执行。使用 `easy4j.schedule.print-log` 控制全局起止日志，使用 `easy4j.schedule.restart-check-delete` 控制重启时清理旧注解触发器，默认均为 true。开启 `dispatch` 后，Worker 通过 `easy4j.schedule.register-type` 选择共享 JDBC 注册库（默认）或 `NACOS`。Nacos 自动继承 Easy4j 的注册连接、命名空间、分组及凭据，`easy4j.schedule.registry-nacos.*` 可覆盖。Worker 可不配置数据源。中心与 Worker 的调度端口默认 19010，同机冲突时只改一端的 `easy4j.schedule.port`。没有数据源地址的中心默认内存调度。Handler 从 `TaskContext.getParameters()` 读取本次业务参数，中心通过 ORM 按命名空间隔离执行历史。关闭自动建表时内置历史与 JDBC 节点注册停用。动态任务可通过 `JobInfo.setDispatch(true).setHandler(name).setWorkerOnly(true)` 限定仅在 Worker 执行，默认允许本机回退。启动读表时可逐行创建一次性或 Cron 任务，已完成行由业务事务标记，参见[启动加载示例](../../../../ej-modules/ej-schedule/README.md#启动读表并按行分发)。角色、回传超时和控制台操作见 [Job Skill](../../job/SKILL.md)。

Quartz 每个调度器默认由 `Easy4jThreads` 创建 25 个平台线程。用 `spring.quartz.properties.org.quartz.threadPool.threadCount` 调整数量，名称前缀、优先级和守护属性沿用 Quartz 配置。

## Logback 日志采集

Easy4j 3.0.5 的 `ej-log` 提供 Logback、请求和操作日志。核对 `io.github.lbkones.log.logback` 和 `EjSysProperties.logback`。Boot 4.2.0 默认控制台和文件均输出文本，关闭数据库自动建表不影响 Logback。

容器只采集标准输出时，下列 Properties 和 YAML 配置任选一种。

```properties
easy4j.server-name=orders
easy4j.logback.console-format=json
easy4j.logback.file-enabled=false
easy4j.logback.mdc-keys=tenantId,requestId
```

```yaml
easy4j:
  server-name: orders
  logback:
    console-format: json
    file-enabled: false
    mdc-keys: [tenantId, requestId]
```

文件采集可改用 `easy4j.logback.file-format=json`，保留默认落盘并设置 `logging.file.name`。显式的 `logging.file.name` 或 `logging.file.path` 在关闭默认落盘后仍然生效。两端可独立选择 `text`、`json`、`ecs`、`gelf` 或 `logstash`，同端的 `logging.structured.format.*` 优先。自定义 XML 需自行配置编码器。更改后重启应用。

Easy4j 的 `json` 格式按行输出，自动提取 MDC 中的链路标识，额外业务键只按 `mdc-keys` 清单写入 `mdc`。Boot 的 ECS、GELF 和 Logstash 默认展开全部 MDC 和 SLF4J 键值对，不应用该清单。要禁用所有格式的上下文字段可设置 `logging.structured.json.context.include=false`。不要记录口令、令牌和完整连接串。字段、文件滚动和采集示例见 [ej-log 使用指南](../../../../ej-modules/ej-log/README.md#logback-应用日志)。

## 初始化项目的配置简写

项目初始化器生成 YAML 和 Properties 时优先用 `easy4j.server-name`、`easy4j.server-port`、`easy4j.flyway-enable` 和 `easy4j.seata-enable`。保持同一含义只配置一次。路由列表、JPA 和自动装配排除项等没有对应简写时保留原生键。

本仓 `EjSysProperties` 已包含 `nacosConfigEnable`、`nacosDiscoveryEnable`，在使用其他版本前先确认这两个字段和引导转换都存在。Spring Cloud Nacos 应用在本地引导配置中用 `easy4j.nacos-config-enable` 和 `easy4j.nacos-discovery-enable` 分别控制订阅与发现，未设置时沿用组件原生行为。需要在开发机注册时加 `easy4j.force-register-to-registry=true`。DNS 和独立配置客户端的订阅继续使用各自的开关。

Boot 4.2.0 上 SCA 服务发现与别名使用 `easy4j.nacos-discovery-group`，缺省继承公共组。开发机只发现服务可设 `spring.cloud.nacos.discovery.register-enabled=false`。匿名环境省略账号和密码。配置热刷新默认通过 `spring.cloud.refresh.never-refreshable` 排除 Hikari 和 Boot 4 的 DruidDataSourceWrapper，应用自行覆盖列表时应保留实际使用的连接池类型，避免重置运行中的连接。

SCA 使用默认的 Spring Cloud Config Data 刷新器时，所有环境处理器通过后才合并到运行环境，同步重绑定和作用域刷新成功后才更新 `ConfigCenterFactory` 和按键订阅。关闭自动刷新后，订阅也不会随推送单独更新。刷新跳过 Quartz 建表探测、Druid 的 JVM 设置、Logback 转换器注册、Seata 全局环境登记和 Knife4j 聚合文档的启动加载。

框架模块在 [EnvironmentRefreshPolicy](../../../../ej-modules/ej-base/src/main/java/io/github/lbkones/base/starter/env/EnvironmentRefreshPolicy.java) 统一维护启动属性和连接池排除项。环境处理器通过 `isRefresh(environment)` 判断是否跳过启动操作，读取原应用的模块默认值时使用 `refreshSource(environment)`。SCA 在绑定前按 `isStartupOnly(key)` 恢复受保护的原始字段，兼容驼峰、下划线、分段和列表下标。新增、修改或删除这些字段均须重启才生效，Spring 环境和 `ConfigCenterFactory` 各自保留原值，不发送对应的按键通知。

同一份 Nacos 文档同时更新 `spring.datasource.druid.max-active`、`spring.quartz.jdbc.initialize-schema` 和 `orders.banner` 时，只有 `orders.banner` 参与热更新。启动字段引用业务键时，环境沿用原解析结果，订阅中心保留原始表达式。普通业务配置仍可更新或删除。启动属性的范围及异常处理见 [Cloud 接入说明](../../../../ej-modules/ej-spring-cloud/readme.md#nacos-配置中心)。

推送刷新失败时，Easy4j 保留上一次有效配置，记录 Data ID、分组和异常，并让客户端确认本次通知。修正配置并发布新内容可再次触发刷新。启动仍按原来的可选导入规则执行，手动刷新仍向调用方报告异常。同步监听器可读取本轮合并的属性，业务代码已产生的外部副作用无法自动撤销。

当前 SCA 的 Sentinel MVC 资源使用路径（如 `/orders`），注解资源使用 `@SentinelResource` 指定的名称。开启 Nacos 配置中心后可订阅 `sentinel-flow-rules` 和 `sentinel-degrade-rules`。网关设置 `spring.cloud.sentinel.enabled=false` 时不安装 Easy4j 流控过滤器和默认规则。同步 HTTP 使用 `easy4jRestClient`，提交 JSON 时显式设置 `Content-Type: application/json`，用例见 [Cloud 接入说明](../../../../ej-modules/ej-spring-cloud/readme.md)。

## 关闭自动建表和后台轮询

本仓单体与 DNS 应用默认查找 `bootstrap` 和 `application` 的 properties、YAML 文件，同目录同一层级下 `application` 的同名属性优先。显式指定 `spring.config.name` 或具体文件时按指定来源读取。配置中心的开关需要在启动时加载成功。检查所属应用的 `Easy4j.isDbAutoDdlDisabled(environment)` 和实际 Data ID、分组及属性优先级。开关变更后重启，已存在的表不会被删除。

本仓版本启动时读取 `easy4j.disabled.db.autoddl`，默认 `false`。设为 `true` 后，Easy4j 跳过内部脚本和实体建表，将框架提供的 JPA 建表默认策略改为 `none`，并停止登记幂等清理、请求日志清理、Leaf 号段刷新、本地消息投递、JDBC Quartz 调度以及 RPC 内置 JDBC 注册和监控任务。应用显式执行的 SQL、Flyway 业务迁移和主动读写仍由应用控制。只需某个模块使用预建表并继续轮询时，优先使用该模块的初始化开关。

禁用时认证服务不会启动数据库会话清理线程。JDBC Quartz 强制禁用 Boot 的表初始化和调度器自动启动，包括已有 `initialize-schema=always` 和 `auto-startup=true` 的情况，内存调度不受影响。下列行为与框架表是否已存在无关。

| 注解或存储 | 请求行为 |
| --- | --- |
| `@WebIdempotent` 选择数据库 | 直接放行，跳过幂等键生成、加锁和释放。显式指定 `StorageTypeEnum.DB` 时，即使 Redis 已启用也不会切换存储。 |
| `@WebIdempotent` 选择 Redis | 照常防重并在请求结束时释放。默认存储在 `easy4j.redis-enable=true` 时选择 Redis，也可显式指定 `StorageTypeEnum.REDIS`。需提供 `redisIdempotentStorage`，无需 JDBC 数据源。 |
| `@RequestLog` | 跳过请求日志采集、打印、同步和异步写库，路径规则不再触发请求日志。 |
| `@OperateLog` | 即使启用了 `@EnableEasy4jOperateLog` 和 `easy4j.operate-log-enable=true`，也跳过操作日志切面，保留业务方法的返回值和异常。 |

禁用时 `ej-seed` 不读写 `sys_work_ip`，也不预加载或定时扫描 `sys_leaf_alloc`。主动按业务键取号仍需先部署号段表。禁用时可通过 `easy4j.seed-worker-id`（0 至 31）显式指定雪花工作节点号，多实例应分别配置不同的值。

启用自动建表时，`ej-seed` 优先使用目标数据库的初始化脚本；缺少兼容脚本时，通过 `DynamicDDL` 和模块实体创建 `sys_leaf_alloc` 与 `sys_work_ip`。实际数据库仍需支持框架对应方言及号段更新所需的事务语义。已有表自动补列，不修改已有列和主键。

`CommonKey` 在首次注册或取号时确定节点号。禁用建表且未配置节点号，或启用建表但无法确定唯一 IP、登记失败、编号耗尽时，参考 MyBatis-Plus `Sequence` 的算法，按网卡 MAC 和进程号推算工作节点号。进程号小于 10 时使用一次随机替代值。机房号仍为 2。五位散列无法保证不同进程的节点号互异。

## 中间件连接简写

本仓 Easy4j 3.0.5 源码的连接语法由 `ej-pure` 的 `io.github.lbkones.pure.net.ConnectionString` 统一处理。配置优先写 `地址@用户名:密码`。例如 `easy4j.data-source-url=jdbc:h2:mem:demo@sa:` 表示空密码。只需要密码或令牌且值可能包含冒号时，用 `地址@:密码`。多个节点用逗号分隔，凭据只在末尾写一次。Spring 配置通过 `${变量名}` 引用凭据。直接调用 `ConnectionString.parse(value)` 时传入已解析的值，使用 `url()`、`username()`、`password()` 读取各字段。原始连接串含凭据，不要写入日志。

Redis 要配置 `easy4j.redis-enable=true`。Nacos 配置中心和注册中心的独立连接优先于公共连接。动态库保留非空分项优先的旧规则。配置迁移时核对[中间件连接简写指南](../../../../docs/connections.md)中的模块、配置键和优先级，原生客户端只接收该客户端支持的地址格式。

## 文件存储

启用 `ej-console` 并配置主库和托管文件后，从[文件存储管理](../../../../ej-modules/ej-console/README.md#文件存储管理)切换实例、上传和管理已登记文件。上传默认私有，公开文件可复制固定地址。控制台入口为 `/e4j/console/index.html#/storage`。

Easy4j 3.0.5 按需引入 `io.github.lbk-ones:ej-storage`。旧工具 `EasyMinio` 继续使用 `easy4j.minio-url` 和原凭据。新配置由 `EjSysProperties.storage` 绑定。

- 单存储 `easy4j.storage.url=local:/srv/files`，多实例用 `easy4j.storage.locations.archive=s3:https://objects.example.org/archive?region=us-east-1@${AK}:${SK}`。目录用 `local` 或已挂载的 `nfs`。S3 兼容端点还支持 `minio/oss/cos/qiniu/unicom/ks3`，可在凭据前配置 `&style=virtual&list=v1`。结构化选项在 `easy4j.storage.stores.<名称>`。多实例需有 `default` 或配置 `easy4j.storage.default-store`。
- 注入 `io.github.lbkones.storage.StorageManager`，`manager.store(null)` 取默认实例。对象操作用 `put(key, input, size, contentType)`、`open(key)`、`stat(key)`、`list(prefix, after, limit)`、`delete(key)`，跨实例用 `manager.transfer(from, key, to, target, move)`。输入和返回流由调用方关闭，容器负责关闭管理器。
- 有主库、Spring JDBC 且未关闭 `easy4j.storage.metadata-enabled` 时，`Easy4j.getContext().get(FileStorage.class)` 获取 `io.github.lbkones.context.api.storage.FileStorage`。`files.upload(null, name, mime, input, size, FileStorage.Visibility.PUBLIC)` 需要精确长度，`url()` 返回 `/e4j/files/{id}`，前端加上下文路径。私有文件用 `PRIVATE`，业务鉴权后 `open(id)`。关闭自动建表须预建 `sys_storage_file`，业务回滚自行 `delete(id)`。详见[存储模块](../../../../ej-modules/ej-storage/README.md)。

## 关闭 Druid 并使用 HikariCP

本仓 `ej-datasource` 的 `easy4j.druid-enable` 默认为 `true`。如果 Druid 无法解析目标数据库的 SQL，设置 `easy4j.druid-enable=false` 并重启应用。单库和多库模式下的主库、动态库统一使用 HikariCP。开关会覆盖旧的连接池类型和 Druid 开启项，清空过滤器列表和 AOP 规则，停用 SQL 防火墙、统计、日志、密码解密、编码转换和 Web 监控。依赖 Druid 解密的应用需通过其他密钥配置源提供凭据。使用其他版本时先确认 `EjSysProperties` 有 `druidEnable` 字段且 `ej-datasource` 支持该开关。

主库保留 `easy4j.data-source-url` 或原生 Spring 连接配置，池参数使用 `spring.datasource.hikari.*`。动态库仍需 `easy4j.dynamic-data-source.enabled=true`，每个库的 `max-active`、`min-idle`、`max-wait` 分别覆盖 HikariCP 的最大连接数、最小空闲数和连接等待时间（毫秒）。`initial-size` 仅适用于 Druid。切换连接池不会改变 ORM 和建表方言的支持范围。

`easy4j.dynamic-data-source.enabled` 默认为 `false`。单库部署时可保留 `@DataSource("report")`，框架忽略注解和库名，沿用主库事务。开启动态路由后，`report` 必须已注册。缺少必要连接参数的条目会被跳过，调用时与未知标识一样抛出 `IllegalStateException`。详见[动态数据源与事务传播](database.md#动态数据源与事务传播)。

## 旧版 Spring Boot 应用独立接入 Nacos

Java 8 + Spring Boot 2.6.4 或 2.7.18 可单独引入 `io.github.lbk-ones:ej-spring-cloud-pure-nacos:3.0.5`，该模块不依赖 `ej-pure`。在主类添加 `io.github.lbkones.scpurenacos.EnableNacosConfigCenter`，用 `spring.cloud.nacos.config.enabled` 控制加载。Boot 2、3 通过环境准备事件接入，Boot 4 沿用环境处理器，均无需手工注册。启用 Spring Cloud bootstrap 时仅主应用在挂载父上下文后加载并订阅，无需额外开关或重复导入 `bootstrap.yml`。需要 `@RefreshScope` 时使用宿主版本的 `spring-cloud-context`。Java 17 上验证的 Boot 3、4 组合及接入示例见[独立 Nacos 模块](../../../../ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/readme.md)。完整 Easy4j Starter 仍按 Java 17、Boot 4.2 接入。

Java 8 + Boot 2.6.4 连接 Nacos Server 2.2.3、2.3.2、2.4.3 或 2.5.2 时，沿用模块传递的 Nacos Client 3.2.2，无需单独声明客户端版本。默认空间可省略 `spring.cloud.nacos.config.namespace` 或填 `public`。首次连接正常且默认空间下所有配置均未找到时，模块会自动以旧版空租户重试并沿用该连接订阅。自定义空间填写实际命名空间 ID，不会切换到默认空间。详见[服务端兼容示例](../../../../ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/readme.md#连接-nacos-server-2x)。

Nacos Server 3.2.2 冷启动期间，管理端发布成功后客户端可能短暂读不到配置。独立模块首次启动时只对未找到的配置补读，主配置和共享配置共用本地 `spring.cloud.nacos.config.startup-retry-timeout` 指定的窗口，默认 `15s`，纯数字按毫秒解析。只使用共享配置时设为 `0` 可跳过补读和等待，首次查询和监听开关保持生效。超时后有可用配置则继续启动，开启刷新的缺失项仍可接收推送。全部不可用时启动失败。若启动必须依赖某份配置，发布后应通过客户端接口核对内容，见[并发启动说明](../../../../ej-modules/ej-spring-cloud/ej-spring-cloud-pure-nacos/readme.md#发布配置后并发启动)。

## Dubbo 3 的 Nacos 配置中心

单体服务按 Nacos 版本选择[独立配置客户端](../../../../ej-modules/ej-config/README.md)，配置组按单项 `?group=`、`easy4j.nacos-config-group`、`easy4j.nacos-group` 依次选择。DNS 的 `ej-nacos-dubbo3` 已提供应用配置订阅，无需再装独立配置客户端。

[DNS](../../../../ej-modules/ej-dns/README.md) 支持公共 Nacos 简写与配置、注册独立连接。按优先级从前到后列出 `easy4j.data-ids`，properties 使用逗号分隔，YAML 也可写成列表。热更新使用当前应用的 `Environment`、`ConfigCenterFactory.get(environment).subscribe(...)` 或 `NacosConfigChangedEvent`。单例中一次性注入的字段需要显式处理变更。SCA 应用继续使用[原有配置路径](../../../../ej-modules/ej-spring-cloud/readme.md)。

## 控制台文案

`easy4j.console.appearance` 控制顶部品牌、首页标题和页脚。按需覆盖，如 `easy4j.console.appearance.home-title=订单运维中心`。空串 `""` 隐藏文字，首页页脚默认隐藏。见 [ej-console 模块说明](../../../../ej-modules/ej-console/README.md#控制台文案)。

## 应用自有的订单配置

下面在现有 Spring Boot 配置中注册应用属性。已有 `@ConfigurationPropertiesScan` 时，确认该类型包含在扫描范围内即可。

```java
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 保存订单应用自己的缓存配置。
 *
 * @param statusCacheTtl 状态缓存的过期时长，默认五分钟
 */
@ConfigurationProperties(prefix = "orders")
record OrderProperties(@DefaultValue("5m") Duration statusCacheTtl) {
}

/**
 * 将订单属性注册到 Spring，供订单组件注入使用。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OrderProperties.class)
class OrderConfiguration {
}
```

```yaml
orders:
  status-cache-ttl: 10m
```

注入 `OrderProperties` 后可通过 `statusCacheTtl()` 获取时长。应用对时长有取值限制时，沿用现有绑定校验。

## 读取框架绑定的配置

`ej-base` 注册 `EjSysProperties`。下例读取 `easy4j.redis-enable` 声明值。启动转换也影响 Redis 启用条件，运行时核对缓存 Bean 是否装配。

```java
import io.github.lbkones.base.properties.EjSysProperties;
import org.springframework.stereotype.Component;

/**
 * 在容器完成绑定后读取 Easy4j 的框架配置。
 */
@Component
class RedisSettings {
    private final EjSysProperties properties;

    /**
     * 注入当前应用的 Easy4j 绑定结果。
     *
     * @param properties 已注册并完成绑定的配置对象
     */
    RedisSettings(EjSysProperties properties) {
        this.properties = properties;
    }

    /**
     * 查询绑定后的 Redis 开关值。
     *
     * @return 框架配置的 Redis 开关
     */
    boolean isRedisEnabled() {
        return properties.isRedisEnable();
    }
}
```
