# ej-log 使用指南

`ej-log` 提供两种日志能力。

| 功能 | 适用场景 | 注解 | 存储表 |
| --- | --- | --- | --- |
| 请求日志 | 记录 HTTP 请求参数、处理状态和耗时 | `@RequestLog` | `sys_log_record` |
| 操作日志 | 记录业务方法的操作类型、操作人和执行结果 | `@OperateLog` | `sys_operation_logs` |

当 `easy4j.disabled.db.autoddl=true` 时，框架跳过请求日志和操作日志，即使表已存在也不记录。请求日志的仅打印模式和路径规则也会跳过。此时不启动请求日志写入线程、清理任务或操作日志切面。以下接入说明适用于允许自动建表的应用。

## 引入模块

使用已包含 `ej-log` 的 easy4j starter，或在基于项目依赖管理的应用中引入模块：

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-log</artifactId>
</dependency>
```

请求日志依赖 Spring MVC。操作日志使用 Spring AOP，需要 AOP 自动配置和相应依赖。两类数据库日志需要配置可用的数据源。请求日志表由内部 ORM 初始化，操作日志启用后会初始化操作日志表，数据库账号需要具备项目所需的建表权限。

## OperateLog 操作日志

### 开启操作日志

在应用的 Spring Boot 启动类或配置类上添加 `@EnableEasy4jOperateLog`：

```java
import easy4j.infra.log.operate.EnableEasy4jOperateLog;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableEasy4jOperateLog
public class Application {
}
```

在配置文件中**显式设置** `easy4j.operate-log-enable=true`。虽然 `EjSysProperties` 中的默认值为 `true`，操作日志自动配置使用 `@ConditionalOnProperty`，该条件要求配置项存在且值为 `true`。

`application.yml`：

```yaml
easy4j:
  operate-log-enable: true
```

`application.properties`：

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

以下 YAML 和 properties 示例表达相同配置。路径规则从上到下匹配第一条，将具体规则放在通配规则前。

`application.yml`：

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

`application.properties`：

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

上面的 `async`、`Asia/Shanghai` 和路径规则是示例选择。写入模式默认是 `sync`，清理时区默认使用系统时区，路径规则默认空列表。

| 配置项（`easy4j.` 前缀） | 默认值 | 说明 |
| --- | --- | --- |
| `operate-log-enable` | 属性默认 `true` | 启动操作日志切面时需要显式配置为 `true` |
| `db-request-log-enable` | `true` | 控制请求日志的 `DB` 模式；设为 `false` 时跳过该模式 |
| `print-request-log` | `false` | 控制 MVC 请求开始、完成等简要应用日志 |
| `cache-http-content-length` | `5242880` | HTTP 请求体缓存上限，单位字节 |
| `request-log.write-mode` | `sync` | 数据库写入模式，支持 `sync`、`async` |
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
