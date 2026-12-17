# ej-log 使用指南

`ej-log` 统一提供应用日志、请求日志和操作日志。根据日志来源选择入口。

| 能力 | 适用场景 | 使用入口 | 输出位置 |
| --- | --- | --- | --- |
| [应用日志](#logback-应用日志) | 业务消息、异常、链路标识和采集器接入 | SLF4J、`@Slf4j` | 控制台、滚动文件 |
| [请求日志](#requestlog-请求日志) | 记录 HTTP 请求参数、处理状态和耗时 | `@RequestLog`、路径规则 | `sys_log_record` 或应用日志 |
| [操作日志](#operatelog-操作日志) | 记录业务方法的操作类型、操作人和执行结果 | `@OperateLog` | `sys_operation_logs` |

`easy4j.disabled.db.autoddl=true` 时，框架跳过请求日志和操作日志，包括请求日志的仅打印模式和路径规则。**Logback 仍可输出普通应用日志**，不需要为此开启自动建表。

## 引入模块

标准、无主库、JPA、Dubbo 3 和 SCA 应用 Starter 已包含 `ej-log`。使用 Easy4j BOM 的其他应用可直接引入以下依赖。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-log</artifactId>
</dependency>
```

请求日志依赖 Spring MVC。操作日志使用 Spring AOP，需要 AOP 自动配置和相应依赖。两类数据库日志需要配置可用的数据源。请求日志表由内部 ORM 初始化，操作日志启用后会初始化操作日志表，数据库账号需要具备项目所需的建表权限。

Logback 实现已并入 `easy4j.infra.log.logback` 包，配置键保持不变。直接声明模块依赖时只需保留 `ej-log`。自定义 XML 中使用的格式化器类名见[格式和优先级](#格式和优先级)。使用默认配置时无需引入 XML。

## Logback 应用日志

本仓 Easy4j 2.1.7 使用 Java 17、Spring Boot 3.5.16 和 Logback 1.5.34。应用继续使用 SLF4J 或 Lombok 的 `@Slf4j`。日志组件在启动时读取配置，负责控制台和滚动文件输出。采集器负责转发、缓冲和重试。修改格式后重启应用。

不设置任何新属性时，控制台和文件均为文本。下面每组 Properties 与 YAML 的效果相同，选一种格式合并到现有应用配置即可。使用 YAML 时把同名根节点下的属性合并在一起。

| 配置键 | 默认值 | 作用 |
| --- | --- | --- |
| `easy4j.logback.console-format` | `text` | 控制台编码格式 |
| `easy4j.logback.file-format` | `text` | 文件编码格式 |
| `easy4j.logback.file-enabled` | `true` | 是否自动提供以主机名命名的日志文件 |
| `easy4j.logback.mdc-keys` | 空集合 | Easy4j JSON 允许附加的 MDC 键，区分大小写 |
| `easy4j.log-path` | `logs` | 自动生成日志文件和归档的目录 |

### 模板一 · 容器只采集标准输出

**application.properties**

```properties
easy4j.server-name=orders
easy4j.logback.console-format=json
easy4j.logback.file-enabled=false
easy4j.logback.mdc-keys=tenantId,requestId
```

**application.yaml**

```yaml
easy4j:
  server-name: orders
  logback:
    console-format: json
    file-enabled: false
    mdc-keys: [tenantId, requestId]
```

也可以通过环境变量 `EASY4J_LOGBACK_CONSOLEFORMAT=json` 和 `EASY4J_LOGBACK_FILEENABLED=false` 设置输出方式。

每条 Logback 事件输出一行 UTF-8 JSON。换行和异常堆栈在字符串内转义，按行解析即可。通过 `easy4j.logback.console-format` 选择结构化格式时，模块默认关闭 Spring 启动横幅。应用显式设置的 `spring.main.banner-mode` 仍然优先。直接调用 `System.out` 的输出不经过编码器，采集时保持 `easy4j.boot.debug` 关闭。容器运行时若另加了日志外层，先解开外层再解析应用 JSON。

`file-enabled=false` 关闭 Easy4j 自动提供的日志文件。要让 Boot 只写控制台，还需确保应用没有显式配置 `logging.file.name`、`logging.file.path` 或自定义文件 appender。

### 模板二 · 控制台文本和滚动 JSON 文件

示例把事件写到 `/var/log/orders/app.log`，按日期和 100 MB 大小滚动。请按部署环境调整目录并确保应用有写入权限。

**application.properties**

```properties
easy4j.server-name=orders
easy4j.logback.console-format=text
easy4j.logback.file-enabled=true
easy4j.logback.file-format=json
easy4j.logback.mdc-keys=tenantId
logging.file.name=/var/log/orders/app.log
logging.logback.rollingpolicy.file-name-pattern=/var/log/orders/app.%d{yyyy-MM-dd}.%i.log
logging.logback.rollingpolicy.max-file-size=100MB
logging.logback.rollingpolicy.max-history=14
logging.logback.rollingpolicy.total-size-cap=5GB
logging.structured.json.add.region=east
logging.structured.json.stacktrace.max-length=16384
```

**application.yaml**

```yaml
easy4j:
  server-name: orders
  logback:
    console-format: text
    file-enabled: true
    file-format: json
    mdc-keys: [tenantId]
logging:
  file:
    name: /var/log/orders/app.log
  logback:
    rollingpolicy:
      file-name-pattern: /var/log/orders/app.%d{yyyy-MM-dd}.%i.log
      max-file-size: 100MB
      max-history: 14
      total-size-cap: 5GB
  structured:
    json:
      add:
        region: east
      stacktrace:
        max-length: 16384
```

同一批事件通常只选一个采集入口，避免控制台和文件重复入库。切换格式时建议换新文件，避免同一个文件混入历史文本。多个实例共享目录时分别指定文件名和归档名。

### 模板三 · 使用原生采集格式

控制台输出 ECS，文件输出 Logstash。示例关闭上下文自动展开，避免未筛选的 MDC 和键值对随日志发送。使用 Graylog 时，可将对应端的格式改为 `gelf`。

**application.properties**

```properties
easy4j.server-name=orders
easy4j.logback.console-format=ecs
easy4j.logback.file-format=logstash
logging.structured.json.context.include=false
```

**application.yaml**

```yaml
easy4j:
  server-name: orders
  logback:
    console-format: ecs
    file-format: logstash
logging:
  structured:
    json:
      context:
        include: false
```

### 格式和优先级

| 输出格式 | 用途与字段 |
| --- | --- |
| `text` | 默认值。保留 Easy4j 文本模板、控制台颜色、简单链路或 Jaeger 转换器及 Seata 开关。 |
| `json` | Easy4j 单行 JSON。包含服务、主机、进程、链路和按清单选择的 MDC 字段。 |
| `ecs` | Boot 原生 Elastic Common Schema，例如 `service.name`、`log.level` 和 `error.stack_trace`。 |
| `gelf` | Boot 原生 Graylog 扩展日志格式，例如 `host`、`short_message`。仅输出 JSON 内容，网络传输由采集器配置。 |
| `logstash` | Boot 原生 Logstash JSON，例如 `@timestamp`、`logger_name` 和 `stack_trace`。可通过 `logging.structured.json.add.application` 补充应用名。 |

- `easy4j.logback.console-format` 和 `easy4j.logback.file-format` 独立选择，默认均为 `text`。格式名忽略大小写，拼写错误会在启动时报告配置键。原生 `logging.structured.format.console` 和 `logging.structured.format.file` 优先于对应简写。结构化编码器不使用文本 `logging.pattern.*`。
- 默认根级别为 `INFO`，可用 `logging.level.*`、`logging.threshold.console` 和 `logging.threshold.file` 调整。默认启用文件，写入 `logs/<主机名>.log`，按日期和 200 MB 大小滚动，归档名为 `<主机名>.yyyy-MM-dd.序号.log`。`easy4j.log-path` 在 Windows 和 Linux 均可修改默认目录。
- 显式的 `logging.file.name` 优先。只有 `logging.file.path` 时 Boot 在该目录下写 `spring.log`。这两种情况下归档位置由 Boot 根据实际文件推导，可用 `logging.logback.rollingpolicy.file-name-pattern` 覆盖。升级时若采集器还指向旧的主机名归档，请一并核对路径。
- 使用自定义 `logback-spring.xml` 或 `logging.config` 时，输出端、滚动和编码器由 XML 决定。模块不会改写应用的 XML。要在其中使用 Easy4j JSON，可在对应 appender 内配置以下编码器。

```xml
<encoder class="org.springframework.boot.logging.logback.StructuredLogEncoder">
    <format>easy4j.infra.log.logback.Easy4jJsonFormatter</format>
    <charset>UTF-8</charset>
</encoder>
```

### Easy4j JSON 字段

```json
{"@timestamp":"2026-12-17T05:30:00.123Z","level":"INFO","service":"orders","host":"orders-01","pid":42,"profiles":["prod"],"logger":"orders.checkout","thread":"main","message":"订单已提交","traceId":"abc","spanId":"def","mdc":{"tenantId":"t1"}}
```

- `@timestamp` 是事件发生时刻，使用 ISO 8601 UTC。`service` 取应用名，缺省使用 `easy4j-service`。无活动 Profile 时省略 `profiles`。异常事件额外带 `errorType` 和 `stack_trace`。
- 链路标识取自事件 MDC 的 `traceId`、`spanId`，也识别 `trace_id`、`span_id`。输出时去掉 Web MVC 给 `traceId` 加的一层方括号。仅由 Jaeger 文本转换器提供且未写入 MDC 的跨度不会被自动提取。缺失标识时省略对应字段。
- 同时开启 `easy4j.seata-enable`（兼容 `seata.enabled`）和 `easy4j.seata-tx-log` 时，从 `X-TX-XID`、`X-TX-BRANCH-ID` 提取 `seataXid` 和 `seataBranchId`。链路和事务原始键不会重复写入 `mdc`。
- `easy4j.logback.mdc-keys` 只适用于 `json`，按大小写精确匹配。默认不附加业务 MDC 或 SLF4J 键值对。业务代码写入 MDC 后应在请求结束时恢复或移除，避免线程复用时串值。
- **Boot 原生 ECS、GELF、Logstash 默认读取全部 MDC 和 SLF4J 键值对**，不经过 Easy4j 的清单和事务字段过滤。可用 `logging.structured.json.context.include=false` 在所有结构化输出端关闭上下文字段，包括链路标识。需要隔离同名字段时设置 `logging.structured.json.context.prefix`。静态附加字段和改名后的键也应避免重名。消息和异常内容不会自动脱敏，切勿写入口令、令牌或完整连接串。

## 采集器输入示例

以下片段对应上面的模板二。按部署环境选择一套，补齐输出、状态存储和访问权限。示例匹配当前文件和未压缩归档。使用压缩归档时按采集器能力调整匹配范围。

### Filebeat

为每个输入保留固定且唯一的 ID。把应用字段放到 `app` 下，可以用 `app.traceId` 查询，并避免覆盖采集器自己的 `host` 和时间字段。参见 [filestream 的 ndjson 解析器](https://www.elastic.co/docs/reference/beats/filebeat/filebeat-input-filestream)。

```yaml
filebeat.inputs:
  - type: filestream
    id: orders-json
    paths: ['/var/log/orders/app*.log']
    parsers:
      - ndjson:
          target: app
          add_error_key: true
```

### Fluent Bit

给 [Tail 输入](https://docs.fluentbit.io/manual/data-pipeline/inputs/tail) 指定 [JSON 解析器](https://docs.fluentbit.io/manual/data-pipeline/parsers/json)，为偏移量数据库提供可写目录。按最大事件字节数调整单行缓冲区，尤其要考虑异常堆栈和转义后的长度。

```yaml
parsers:
  - name: orders_json
    format: json
pipeline:
  inputs:
    - name: tail
      tag: orders
      path: /var/log/orders/app*.log
      db: /var/lib/fluent-bit/orders.db
      buffer_max_size: 1M
      parser: orders_json
```

### OpenTelemetry Collector

把 [File Log Receiver](https://github.com/open-telemetry/opentelemetry-collector-contrib/tree/main/receiver/filelogreceiver) 加入现有 logs 管道。使用 [JSON 解析器](https://github.com/open-telemetry/opentelemetry-collector-contrib/blob/main/pkg/stanza/docs/operators/json_parser.md) 提取字段并指定事件时间和级别。旧版发行包可能沿用 `filelog` 组件名。此处 `traceId` 作为普通属性保留。

```yaml
receivers:
  file_log/orders:
    include: ['/var/log/orders/app*.log']
    operators:
      - type: json_parser
        timestamp:
          parse_from: 'attributes["@timestamp"]'
          layout_type: gotime
          layout: '2006-01-02T15:04:05.999999999Z07:00'
        severity:
          parse_from: attributes.level
```

## OperateLog 操作日志

### 开启操作日志

在应用的 Spring Boot 启动类或配置类上添加 `@EnableEasy4jOperateLog`。

```java
import easy4j.infra.log.operate.EnableEasy4jOperateLog;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableEasy4jOperateLog
public class Application {
}
```

在配置文件中**显式设置** `easy4j.operate-log-enable=true`。虽然 `EjSysProperties` 中的默认值为 `true`，操作日志自动配置使用 `@ConditionalOnProperty`，该条件要求配置项存在且值为 `true`。

**application.yaml**

```yaml
easy4j:
  operate-log-enable: true
```

**application.properties**

```properties
easy4j.operate-log-enable=true
```

切面通过 Spring AOP 生效，需要通过 Spring 管理的代理调用方法。同一个对象内部直接调用自身方法时，调用不会经过代理。开关在启动时也控制切面是否创建，启动时未启用的应用需要重新启动才能创建切面。

### 标注业务方法

```java
import easy4j.infra.log.operate.OperateLog;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

    @OperateLog(
        module = "order",
        action = "cancel",
        description = "取消订单",
        businessType = "ORDER",
        businessIdExpression = "orderId",
        recordParams = true,
        recordResult = true
    )
    public String cancelOrder(String orderId) {
        return "取消成功";
    }
}
```

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `module` | 必填 | 操作所属模块，如 `order` |
| `action` | 必填 | 操作动作，如 `create`、`cancel` |
| `description` | 空字符串 | 操作描述 |
| `businessType` | 空字符串 | 业务类型 |
| `businessNo` | 空字符串 | 业务流水号，未指定时依次尝试请求头 `X-BN`、当前 traceId、UUID |
| `businessIdExpression` | 空字符串 | 从方法参数提取业务主键，支持参数名和 SpEL，例如 `orderId` 或 `#order.id` |
| `recordParams` | `false` | 记录方法参数及其 JSON 序列化内容 |
| `recordResult` | `false` | 记录返回值，JSON 字符串超过 5000 字符时截断 |

表达式和参数记录依赖运行时可获取方法参数名。使用 Maven 编译时可通过 `maven-compiler-plugin` 的 `<parameters>true</parameters>` 保留参数名。表达式在目标方法执行前求值，应使用当前方法参数。

切面尝试从 `X-USER-ID`、`X-USER-NAME` 和当前用户上下文获取操作人，从请求获取 IP、User-Agent、方法和路径。方法正常返回时记录成功，捕获到 `Exception` 时记录失败及异常消息。日志通过操作日志线程池异步写入 `sys_operation_logs`。

`recordParams` 和 `recordResult` 可能保存业务对象中的敏感信息，当前操作日志实现未对这些字段统一脱敏。启用前应确认参数和返回值适合记录。

## RequestLog 请求日志

### 标注 Controller 方法

```java
import easy4j.infra.log.DbLog;
import easy4j.infra.log.RequestLog;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OrderController {

    @RequestLog(tag = "order-cancel", tagDesc = "取消订单")
    @PostMapping("/orders/{orderId}/cancel")
    public String cancel(@PathVariable String orderId) {
        DbLog.putTargetId(orderId);
        DbLog.putRemark("发起订单取消");
        return "ok";
    }

    @RequestLog(writeToDb = false)
    @PostMapping("/orders/preview")
    public String preview() {
        return "ok";
    }
}
```

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `tag` | 空字符串 | 日志标签，未指定时使用请求 URI |
| `tagDesc` | 空字符串 | 标签描述，未指定时使用类名和方法名 |
| `writeToDb` | `true` | `true` 默认写入数据库，`false` 输出应用日志 |

`DbLog.putRemark(...)`、`putParams(...)`、`putTargetId(...)` 和 `putTargetId2(...)` 可在当前日志上下文中补充数据。

### 全部配置

以下 YAML 和 Properties 示例表达相同配置。路径规则从上到下匹配第一条，将具体规则放在通配规则前。

**application.yaml**

```yaml
easy4j:
  operate-log-enable: true
  db-request-log-enable: true
  print-request-log: false
  cache-http-content-length: 5242880
  request-log:
    write-mode: async
    sample-rate: 1.0
    slow-millis: 1000
    max-parameter-bytes: 16384
    batch:
      queue-size: 10000
      size: 100
      flush-millis: 1000
    executor:
      core-size: 2
      max-size: 4
      queue-size: 500
    cleanup:
      enabled: true
      cron: "0 0 2 * * *"
      zone: Asia/Shanghai
      retention-days: 7
      batch-size: 500
      max-batches: 20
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
        mode: "OFF"
      - method: POST
        path: /api/orders/**
        mode: DB
        sample-rate: 0.2
```

**application.properties**

```properties
easy4j.operate-log-enable=true
easy4j.db-request-log-enable=true
easy4j.print-request-log=false
easy4j.cache-http-content-length=5242880
easy4j.request-log.write-mode=async
easy4j.request-log.sample-rate=1.0
easy4j.request-log.slow-millis=1000
easy4j.request-log.max-parameter-bytes=16384
easy4j.request-log.batch.queue-size=10000
easy4j.request-log.batch.size=100
easy4j.request-log.batch.flush-millis=1000
easy4j.request-log.executor.core-size=2
easy4j.request-log.executor.max-size=4
easy4j.request-log.executor.queue-size=500
easy4j.request-log.cleanup.enabled=true
easy4j.request-log.cleanup.cron=0 0 2 * * *
easy4j.request-log.cleanup.zone=Asia/Shanghai
easy4j.request-log.cleanup.retention-days=7
easy4j.request-log.cleanup.batch-size=500
easy4j.request-log.cleanup.max-batches=20
easy4j.request-log.rules[0].method=GET
easy4j.request-log.rules[0].path=/api/temporary/**
easy4j.request-log.rules[0].include-unannotated=true
easy4j.request-log.rules[0].mode=PRINT
easy4j.request-log.rules[0].sample-rate=0.1
easy4j.request-log.rules[1].method=POST
easy4j.request-log.rules[1].path=/api/orders/preview
easy4j.request-log.rules[1].mode=PRINT
easy4j.request-log.rules[2].path=/api/orders/internal/**
easy4j.request-log.rules[2].mode=OFF
easy4j.request-log.rules[3].method=POST
easy4j.request-log.rules[3].path=/api/orders/**
easy4j.request-log.rules[3].mode=DB
easy4j.request-log.rules[3].sample-rate=0.2
```

写入模式默认是 `async`。示例指定了 `Asia/Shanghai` 和路径规则，缺省时使用系统时区和空规则列表。

| 配置项（`easy4j.` 前缀） | 默认值 | 说明 |
| --- | --- | --- |
| `operate-log-enable` | 属性默认 `true` | 启动操作日志切面时需要显式配置为 `true` |
| `db-request-log-enable` | `true` | 控制请求日志的 `DB` 模式；设为 `false` 时跳过该模式 |
| `print-request-log` | `false` | 控制 MVC 请求开始、完成等简要应用日志 |
| `cache-http-content-length` | `5242880` | HTTP 请求体缓存上限，单位字节 |
| `request-log.write-mode` | `async` | 数据库写入模式，支持 `sync`、`async`。无效值回退到 `sync` |
| `request-log.sample-rate` | `1.0` | 普通成功请求的保留比例，范围 `0.0` 至 `1.0` |
| `request-log.slow-millis` | `1000` | 慢请求阈值，单位毫秒 |
| `request-log.max-parameter-bytes` | `16384` | 序列化后的参数大小上限，最小按 1024 字节处理 |
| `request-log.batch.queue-size` | `10000` | 异步批量写入队列容量 |
| `request-log.batch.size` | `100` | 单批最大记录数 |
| `request-log.batch.flush-millis` | `1000` | 批次聚合等待时间，实际限制为 10 至 10000 毫秒 |
| `request-log.executor.core-size` | `2` | `sync` 模式完成更新线程池的核心线程数 |
| `request-log.executor.max-size` | `4` | 线程池最大线程数 |
| `request-log.executor.queue-size` | `500` | 线程池队列容量 |
| `request-log.cleanup.enabled` | `true` | 启用请求日志表定时清理 |
| `request-log.cleanup.cron` | `0 0 2 * * *` | 清理调度的 Spring Cron 表达式 |
| `request-log.cleanup.zone` | 系统时区 | 清理调度及保留期使用的时区 |
| `request-log.cleanup.retention-days` | `7` | 保留的自然日天数 |
| `request-log.cleanup.batch-size` | `500` | 单次删除的最大记录数 |
| `request-log.cleanup.max-batches` | `20` | 单轮最多执行的删除批次 |
| `request-log.rules` | 空列表 | 按顺序匹配的路径规则 |

配置类位于 `ej-base` 的 `EjSysProperties.requestLog`，具体字段见 `EjLogProperties`。路径规则、写入模式、采样率和清理保留天数从当前环境读取。线程池、批处理队列和清理调度在组件创建或调度注册时读取配置。

### 路径规则和采样

规则的 `path` 支持 Ant 风格通配符，匹配时排除 context path。`method` 可省略，省略时匹配所有 HTTP 方法。`include-unannotated` 默认不启用，设置为 `true` 后，可临时记录匹配的未标注接口。

`mode` 支持 `OFF`、`PRINT` 和 `DB`。规则未设置 `mode` 时，标注接口遵循注解的 `writeToDb`，未标注接口默认采用 `DB`。`@RequestLog(writeToDb = false)` 限制该方法不写库，规则可以关闭记录。全局 `db-request-log-enable=false` 时，`DB` 模式跳过，显式 `PRINT` 模式仍可工作。

`sample-rate` 可在规则中覆盖全局值。`DB` 的 `async` 模式在请求完成后对普通成功请求采样，HTTP 失败、`EasyResult` 业务失败、异常和达到慢请求阈值的记录保留。未标注接口在 `PRINT` 和 `DB` 的 `sync` 模式下于请求开始时采样，未命中的请求即使后续失败或变慢也不会记录。已标注接口的 `PRINT` 和 `sync` 模式不按采样率筛选。

### 写入与清理

- `sync` 在请求开始时同步插入初始记录，请求结束后通过线程池异步更新状态和耗时。请求处理中可查到初始记录。
- `async` 在请求完成后将完整记录放入有界队列，后台按批写入。批量失败时会逐条重试。队列满或关闭时拒绝新记录并记录警告，进程异常退出、数据库持续故障或关闭等待超时时，未完成的记录可能丢失。
- 定时清理处理 `sys_log_record` 中过期的记录，包括其他使用 `DbLog` 写入该表的日志。每轮使用分布式锁并按配置分批删除。`sys_operation_logs` 使用独立的表，需要根据项目的运维策略管理。

可通过 `RequestLogBatchWriter.metrics()` 查看异步队列和写入计数，通过 `LogInterceptor.getWriteMetrics()` 查看采样与同步模式提交计数。两者是进程内 Java API。

### 请求内容和查询

请求日志将 query、表单参数和 JSON 请求体分别放入参数摘要。JSON 只缓存业务实际读取的内容，超过请求体缓存上限会标记截断。文件上传记录字段名、文件名、大小和媒体类型。其他请求体类型主要记录长度。

请求日志会遮盖名称匹配 `password`、`passwd`、`token`、`authorization`、`secret` 的字段。使用请求解密时，日志可能记录解密后的内容。业务自定义字段、通过 `DbLog` 追加的内容及操作日志参数应结合实际数据检查。

可通过 `DbLog.queryByTraceId(traceId, from, to, pageNo, pageSize)` 按链路 ID 和时间范围分页查询，页大小最大为 200。该方法返回 `PageRes`，如需提供 HTTP 查询接口，应在应用中实现并控制访问权限。
