# ej-rpc
基于 Netty 的轻量 RPC，默认使用 Easy4j 二进制协议。可在同一个端口同时提供 Easy4j 和 HTTP/JSON。Easy4j 二进制协议支持 Kryo、Hessian 和 Jackson 序列化。

Kryo 类型编号按类名生成，使用 Kryo 的提供者和消费者需一起升级。

### 服务发现

客户端读取并订阅服务实例，JDBC 通过轮询更新，Nacos 通过 Naming 推送更新。详见[服务发现逻辑](service-discovery.md)。

### 服务注册

服务提供者将自身元数据信息定时上报到注册中心去（√）
- 单服务注册（大粒度）（√）
- 自定义服务注册（细粒度）（√）
- [自定义 ServerHandler 调用](#serverhandler-扩展)

### 服务调用

以动态代理的方式代理接口，然后组装请求体，发起网络通讯，并等待结果（√）
- 泛化调用（√）
- 广播调用（√）
- 直连调用（√）
- spring代理调用（√）

框架模块只依赖 `ej-context` 时，宿主应用引入 `ej-rpc` 并启用 `@EnableEasy4jRpc`。上下文刷新完成后可按类型获取单播代理。服务发现和直连引用沿用普通 RPC 配置，连接由 RPC 容器统一回收。

```java
Easy4jRpcClient client = context.get(Easy4jRpcClient.class);
OrderApi orders = client.reference("orders", OrderApi.class);
```

`context` 是注入的 `Easy4jContext`，接口位于 `easy4j.infra.context.api.rpc`。客户端回调在关闭服务监听时仍可用。内置模块可用 Java SPI `RpcPayloadTypes` 显式声明需要序列化的 DTO，双方保持同一契约。仅本机直连时，服务端可设置 `easy4j.rpc.server.bind-address=127.0.0.1`，默认留空使用原有通配监听。

直连地址可配置在 `@RpcProxy(url = "...")` 或 `easy4j.rpc.reference.<服务名>.url`。例如 `http://127.0.0.1:9898` 选择 HTTP，`easy4j://127.0.0.1:9898` 选择 Easy4j。旧的 `127.0.0.1:9898` 写法继续使用客户端默认协议。

#### 按引用配置协议、版本和序列化

`@RpcProxy` 可以设置 `protocol`、`serialization` 和 `version`。`@RpcService(version = "2.0.0")` 导出指定版本。未指定版本时使用 `1.0.0`，查找时精确匹配。直连地址的 scheme 与 `@RpcProxy.protocol` 互斥，Spring 启动时会校验。URL 的其他显式参数优先于注解默认值。

```java
@RpcProxy(value = "orders", protocol = "easy4j", version = "2.0.0", serialization = "kryo")
private OrderApi orders;

OrderApi direct = RpcUrlClient.createProxy(OrderApi.class,
        "http://127.0.0.1:9898/rpc?service=orders&version=2.0.0&serialization=jackson");
RpcResponse probe = RpcUrlClient.echo("easy4j://127.0.0.1:9898?service=orders&version=2.0.0");
```

| 参数 | 含义 |
| --- | --- |
| `service` | 直连远端服务名。发现和 `injvm` 使用路径中的服务名，例如 `easy4j:///orders`。 |
| `version` | 目标服务版本。 |
| `serialization` | `kryo`、`hessian` 或 `jackson`。HTTP 使用 `jackson`。 |
| `timeoutMillis` | 调用总超时，单位为毫秒。 |
| `retryMaxCount` | 额外尝试次数，`0` 禁用自动重试。 |
| `broadcast`、`broadcastAsync` | 仅用于服务发现的广播选项。异步广播需要同时启用广播。 |

当前应用已导出匹配的服务名、版本与接口，并且引用没有指定远程协议或直连地址时，代理使用 `injvm`。例如 `injvm:///orders?version=2.0.0`。本地请求也会经过 RPC 过滤链，但不进行网络传输和序列化。内置 `echo` 可探测已导出服务的具体版本。

Easy4j 使用 V1 报文头。请求、响应和框架错误统一使用 `CALL_REQUEST`、`CALL_RESPONSE` 和 `CALL_ERROR`。每个业务请求都携带服务版本、序列化器标识和由 Maven 写入的 `ej-rpc` 包版本。HTTP 继续使用 `POST /rpc`。服务端通过 `easy4j.rpc.server.serializations` 控制 Easy4j 调用可用的序列化器。

#### 调用失败与配置校验

- 配置错误会在引用初始化时报告。常见原因包括同时填写 `@RpcProxy.protocol` 和 URL scheme、URL 参数重复、HTTP 指定非 Jackson 序列化，以及显式选择 `injvm` 时找不到匹配导出。
- 服务发现没有匹配实例时，错误信息包含服务名、协议、版本和序列化要求。Spring 默认在启动阶段检查远程引用。`easy4j.rpc.client.check=false` 可允许消费者先启动，调用时仍会执行匹配。
- 直连请求的目标服务存在但版本缺失时，服务端返回 `SERVICE_VERSION_NOT_FOUND`。Easy4j 提供方未启用请求的序列化方式时返回 `UNSUPPORTED_SERIALIZATION`。

### 服务治理

服务治理以**服务名和实例地址**为粒度。提供者将心跳、上报的连接数、权重及支持的协议写入节点路径 `/e4j/node/<服务名>/<IP:端口>`。治理策略单独保存到 `/e4j/service/<服务名>/<IP:端口>`，由 JDBC 或 Nacos 持久保存。Nacos 节点位于配置的分组，治理策略位于 `<group>_POLICY`。使用 `register-type=none` 时走直连，不读取注册中心策略。

#### 可配置的策略

| 字段 | 生效方式 |
| --- | --- |
| `disabled` | 提供者将禁用状态带入心跳，消费者发现该状态后停止为这个服务选择该实例。显式 URL 直连不经过节点筛选，也不会中断已经发出的请求。 |
| `weight` | 实例上报的基础权重，至少为 1。未设置实例权重时取 `easy4j.rpc.server.weight`。加权轮询使用上报的权重。 |
| `lbType` | 通过注册中心选节点时使用的算法。消费者取第一个可用候选实例上的算法配置，缺省使用 `easy4j.rpc.lb-type`。建议对整个服务的实例设置同一种算法，避免候选列表变化时切换算法。 |
| `invokeTimeOutMillis` | 该实例的传输阶段总超时，单位为毫秒，覆盖代理参数和全局配置。 |
| `invokeRetryMaxCount` | 该实例允许的额外重试次数，`0` 表示禁用自动重试。 |
| `retryType` | `BLOCK` 只在确认请求未发送且仍有预算时重试。服务发现调用最多切换一次，直连继续使用指定地址。旧值 `ASYNC` 不再触发后台重放。 |

`qps` 当前仅作为策略字段保存。QPS 限流和熔断需要由应用层实现。

负载均衡在通过注册中心发现并筛出健康、未禁用、支持所选协议的实例之后执行。

| 算法 | 路由依据 |
| --- | --- |
| `ROUND_ROBIN` | 默认算法，在候选实例间轮询。 |
| `WEIGHT_ROUND_BING` | 平滑加权轮询，枚举值按此拼写填写。 |
| `RANDOM` | 在候选实例间随机选择。 |
| `LEAST_CONNECTIONS` | 选择最近一次心跳中连接数最少的实例，连接数随心跳刷新。 |
| `PERFORMANCE_BASED` | 使用平滑加权轮询，提供者根据系统 CPU 使用率调整上报权重。 |

#### 配置示例

`application.properties` 示例：

```properties
easy4j.rpc.lb-type=ROUND_ROBIN
easy4j.rpc.server.weight=1
easy4j.rpc.server.heart-info-report-fix-rate-milli=5000
# 可选，显式设置消费者判定心跳过期的阈值（毫秒）
# easy4j.rpc.server.heart-death-fix-rate-milli=20000
```

心跳上报间隔默认 5 秒。未设置过期阈值时，消费者使用本地的心跳间隔配置计算阈值。JDBC 模式取两倍心跳间隔加 JDBC 轮询周期，其他模式取三倍心跳间隔。提供者和消费者应使用一致的心跳间隔配置。

#### 动态更新实例策略

在已启动注册中心的应用中，通过 `IntegratedFactory.getServiceControl()` 取得当前客户端的治理入口，通过 `control(服务名, 实例地址, 更新回调)` 更新策略。服务名和地址应使用注册中心里的值，地址格式是 `IP:端口`。

```java
import easy4j.infra.registry.RetryType;
import easy4j.infra.registry.ServiceControl;
import easy4j.infra.rpc.enums.LbType;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.utils.Host;

ServiceControl governance = IntegratedFactory.getServiceControl();
Host provider = Host.of("10.0.0.12:9898");

/*
 * 暂停向该实例分配这个服务的新请求。恢复时将 disabled 设为 false。
 */
boolean disabled = governance.control("hello", provider,
        policy -> policy.setDisabled(true));

/*
 * 将算法和客户端策略应用到这个服务当前发现的全部实例。
 */
boolean updated = governance.control("hello", null, policy -> {
    policy.setLbType(LbType.WEIGHT_ROUND_BING.name());
    policy.setInvokeTimeOutMillis(3000L);
    policy.setInvokeRetryMaxCount(2);
    policy.setRetryType(RetryType.BLOCK);
});
```

`host=null` 会逐个更新当前注册的实例。后续新注册的实例使用自身地址对应的策略或全局默认值。返回 `true` 表示至少更新了一个实例且本次循环无异常。返回 `false` 时应核对匹配实例和服务端日志，批量写入中途失败可能已更新部分实例。

治理策略由 JDBC 轮询或 Nacos Naming 订阅同步。写入进程会立即更新本地策略缓存，其他应用监听到变化后刷新，单条策略缓存也会在写入约 30 秒后过期。禁用和权重变更还要等待提供者上报新心跳，以及消费者观察到节点更新。用于发布摘流时，应确认消费者已经停止选择该实例，再关闭服务。

### RPC 指标采集与存储

服务端和客户端通过 `RpcObserver` 提交调用结果，后台采集器封存窗口和实例快照。内置 JDBC 存储按采集进程和窗口幂等写入，并维护分钟和五分钟汇总。

```yaml
easy4j:
  rpc:
    monitor:
      enabled: true
      environment: production
      interval: 15s
      retention: 7d
      minute-retention: 30d
      five-minute-retention: 90d
      storage:
        type: jdbc
        url: "jdbc:postgresql://db-host:5432/rpc_monitor@rpc_writer:${RPC_MONITOR_WRITE_PASSWORD}"
```

- 采集默认关闭。启用后，采集间隔为可整除 60 秒的正整数秒。同一环境的写入者应使用相同的粒度和保留配置。
- JDBC 写入使用 `ej-db-access` ORM，由 ORM 根据实际连接选择数据库方言。Spring 启动时，内置写入端默认使用 `DynamicDDL` 从实体初始化窗口表和快照表，沿用已有表及复合键。启动时建表失败会在后续采集时重试。预先建表时可配置 `initialize-schema: false`，写入账号只需数据访问权限。
- 新建 `rpc_monitor_instance` 表的 CPU、内存和磁盘使用率列采用 `DECIMAL(24,18)`。已有浮点列可继续读写，转换列类型由应用数据库迁移处理。
- 写入连接使用 `storage.url` 简写，原来的 `storage.username` 和 `storage.password` 可补齐缺少的凭据。省略 `storage.url` 时，采集器使用应用中可唯一选定的数据源。
- 采集线程会有界重试失败批次。若由一个采集节点负责清理，其余节点可配置 `cleanup: false`。
- Elasticsearch、MongoDB 等写入后端可提供自己的 `RpcMetricStore` Bean。默认采集器提交不可变的 `RpcMetricBatch`，后端根据窗口和实例身份幂等写入，自主管理文档结构、索引和保留策略。替换采集策略时可提供自己的 `RpcObserver` Bean。程序化使用时可构造 `RpcMonitorCollector`，通过 `E4jRpcConfig.setObserver` 装配，由调用方负责关闭。

监控页面和独立查询数据源见 [ej-rpc-monitor](../ej-rpc-monitor/README.md)。

### 快速开始

在应用中引入 `io.github.lbk-ones:ej-rpc:2.1.7`。下面的默认版本示例可以配合[双协议直连配置](#协议配置)运行。提供者暴露契约，消费者引用同一个接口。

启用 `@EnableEasy4jRpc` 后，服务端和直连客户端共用默认端口 `9898`。已有 Spring 数据源时默认使用 JDBC 注册和发现，提供方与消费方共享注册库即可，注册中心会返回服务端实际端口。未指定注册类型且缺少注册库和宿主数据源时，Spring 应用默认启用直连和本地调用。显式配置 `easy4j.rpc.register-type=jdbc` 仍要求数据库可用。

纯消费端直连同一台机器上的服务时可使用以下配置。

```properties
easy4j.rpc.server.disabled=true
easy4j.rpc.client.host=127.0.0.1
```

同机多个提供端发生端口冲突时，修改冲突实例的 `easy4j.rpc.server.port`，直连它的客户端同步设置 `easy4j.rpc.client.port`。服务端显式使用 `0` 可由系统分配端口。启动日志列出实际地址、服务名以及可复制的客户端配置。跨主机直连请使用客户端可达的地址。

远程单播优先使用注解或调用者传入的地址，其次使用 `easy4j.rpc.reference.<服务名>.url`，最后才使用 `easy4j.rpc.client.host`。统一主机不参与广播和显式 `injvm` 路由。使用服务发现时请留空统一主机。

#### 提供者

```java

import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import easy4j.infra.rpc.integrated.spring.annotations.RpcService;
import org.springframework.boot.SpringApplication;
import easy4j.infra.base.starter.Easy4JStarter;

@Easy4JStarter
@EnableEasy4jRpc
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}

@RpcService(serviceName = "hello")
public interface IApiService {
    String hello(String name);
}
// RpcService 注解在接口和实现类添加都生效，实现类的优先级高于接口
// 服务名与应用名不同时，实例也会以该服务名注册。
// 不管是接口还是实现类添加了 这个类都会注册到springIOC容器里面去
@RpcService(serviceName = "hello")
public class IApiServiceImpl implements IApiService {
    public String hello(String name){
        return "hello" + name + "!";
    }
}
```
#### 消费者

```java

import easy4j.infra.rpc.integrated.spring.annotations.RpcProxy;
import org.springframework.stereotype.Service;

@Service
public class Consumer {

    @RpcProxy("hello")
    IApiService iApiService;

    public void hello() {
        String res = iApiService.hello("bk");
        System.out.println(res);
    }
}


```
### 协议配置

服务端通过 `easy4j.rpc.server.protocols` 启用协议，消费者通过 `easy4j.rpc.client.protocol` 选择服务发现时使用的协议。两端默认都是 `easy4j`。开启注册中心时，消费者按协议、服务版本和实际使用的序列化方式筛选健康实例。Easy4j 默认使用 `easy4j.rpc.serializable-type`（`KRYO`），也可通过引用单独指定；HTTP 固定使用 Jackson JSON。

下面的配置在同一个端口监听 Easy4j 和 HTTP。配置中的 `hello` 引用通过 HTTP 直连。切换为 Easy4j 时，将引用 URL 改为 `easy4j://127.0.0.1:9898`。

```yaml
spring:
  application:
    name: hello
easy4j:
  rpc:
    register-type: none
    server:
      port: 9898
      protocols: [easy4j, http]
    client:
      protocol: easy4j
    reference:
      hello:
        url: http://127.0.0.1:9898
```

对应的 `application.properties`：

```properties
spring.application.name=hello
easy4j.rpc.register-type=none
easy4j.rpc.server.port=9898
easy4j.rpc.server.protocols[0]=easy4j
easy4j.rpc.server.protocols[1]=http
easy4j.rpc.client.protocol=easy4j
easy4j.rpc.reference.hello.url=http://127.0.0.1:9898
```

只运行消费端时可设置 `easy4j.rpc.server.disabled=true`。Easy4j 和 HTTP 的普通调用都要求目标方法已导出。Spring 中使用 `@RpcService` 导出契约，独立运行时在 `RpcServer.bind()` 前使用 `server.export("hello", IApiService.class, implementation)` 导出接口。指定版本时使用 `server.export("hello", "2.0.0", IApiService.class, implementation)`。HTTP 服务通过 `POST /rpc` 接收 `application/json`。

同一应用需要额外开启模块专用的直连监听时，使用独立的 `E4jRpcConfig`，设置 `RegisterType.NONE` 后通过 `RpcServer.isolated(config)` 创建服务端。仍需依次导出、绑定，并在模块关闭时调用 `close()`。独立端口只接收本实例的导出方法和内置探活，保留宿主服务的启动时间、全局端口、连接统计和注册中心。

```http
POST /rpc HTTP/1.1
Host: localhost:9898
Content-Type: application/json

{
  "serviceName": "hello",
  "interfaceIdentify": "com.example.IApiService",
  "methodName": "hello",
  "parameterTypes": ["java.lang.String"],
  "parameters": ["bk"]
}
```

响应遵循 `RpcResponse`，其中 `code: 200` 表示 RPC 调用成功，`result` 包含结果。声明 `parameterTypes` 可以精确匹配重载方法。

### RPC 过滤链

过滤器适用于请求检查、链路标识透传和响应处理。通过 `RpcProxyFactory` 创建的代理（包括 `@RpcProxy` 注入的代理）和泛化代理会进入客户端过滤链。直接调用 `RpcClient.sendRequestSync(...)` 或 `sendRequestASync(...)` 会从传输入口发送，请求若需要客户端过滤器，可使用代理或 `RpcClientWrapper`。服务端在业务方法或 `ServerHandler` 执行前后运行服务端过滤器。

- **选择执行端**：使用 `@Activate(group = ExecutorSide.CLIENT)`、`SERVER` 或 `ALL`。未使用注解时，框架读取 `getExecutorSide()`，默认是 `ALL`。可选的 `hasValue` 在选链时检查上下文属性或上下文附件，要求列出的键均有值。如果条件取决于当前链前序过滤器写入的值，在 `invoke` 内判断。
- **请求阶段**：按 `getPriority()` 从小到大执行。调用 `chain.invoke(context)` 继续下一个过滤器。需要直接返回时，先 `context.setRpcResponse(response)`，再 `context.interrupted()`。这种提前返回会跳过后续请求处理和响应回调。
- **响应阶段**：通过 `onResponse(...)` 按同样的优先级顺序处理结果。请求阶段的异常进入 `onError(...)`，默认记录到上下文。响应回调抛出异常会结束本阶段。客户端的内置异常过滤器会把失败响应转换为异常。
- **附件透传**：客户端可用 `context.setAttachment(key, value)` 写入上下文，内置附件过滤器随后合并到 `RpcRequest`。服务端通过 `context.getRpcRequest().takeAttachmentValue(key)` 读取。自定义透传过滤器应在内置附件过滤器之前执行。

示例为每次代理调用添加链路 ID。

```java
package com.example.rpc;

import easy4j.infra.rpc.enums.ExecutorSide;
import easy4j.infra.rpc.filter.Activate;
import easy4j.infra.rpc.filter.RpcFilter;
import easy4j.infra.rpc.filter.RpcFilterChain;
import easy4j.infra.rpc.filter.RpcFilterContext;

import java.util.UUID;

@Activate(group = ExecutorSide.CLIENT)
public class TraceIdFilter implements RpcFilter {
    @Override
    public void invoke(RpcFilterContext context, RpcFilterChain chain, ExecutorSide side) {
        context.setAttachment("traceId", UUID.randomUUID().toString());
        chain.invoke(context);
    }
}
```

在实现类所在模块创建 `src/main/resources/META-INF/services/easy4j.infra.rpc.filter.RpcFilter`，每行填写一个实现类的全限定名。

```text
com.example.rpc.TraceIdFilter
```

### 客户端超时与重试

```yaml
easy4j:
  rpc:
    retry-type: BLOCK
    invoke-retry-max-count: 2
    client:
      connect-time-out-millis: 1000
      invoke-time-out-millis: 3000
```

对应的 `application.properties`：

```properties
easy4j.rpc.retry-type=BLOCK
easy4j.rpc.invoke-retry-max-count=2
easy4j.rpc.client.connect-time-out-millis=1000
easy4j.rpc.client.invoke-time-out-millis=3000
```

- **参数优先级**：调用超时和最大重试次数依次取实例治理策略、URL 或注解中的引用参数、全局配置。重试模式依次取实例治理策略和全局 `retry-type`。示例中的 `2` 对直连表示最多重试两次，服务发现调用最多切换一次实例。
- **总预算**：同步调用在选定目标后，为传输阶段分配一份总预算。建连、发送、等待响应和阻塞重试共用这份预算。每次尝试只拿到剩余时间。服务发现调用确认请求未发送后可以切换到其他候选，直连仍使用指定地址。默认建连预算为 500 毫秒，可用 `easy4j.rpc.client.connect-time-out-millis` 调整。
- **允许重试的失败**：仅在 `BLOCK` 下，协议确认请求尚未开始发送并抛出 `RpcNotSentException` 时才重试，例如连接被拒绝。收到业务失败响应、发送后断连、写入结果不明或响应超时均不会触发自动重试。
- **结果未知**：收到 `RpcOutcomeUnknownException` 或等待响应超时时，服务端可能已经执行完毕。写操作可通过业务单号查询处理状态，或使用服务端认可的幂等键再提交。
- **异步调用**：`sendRequestASync` 只尝试一次，失败通过返回的 `ChannelFuture` 通知。Easy4j 的 Future 反映写入状态，HTTP 的 Future 等待响应交换结束。故障转移流程与实测结果见[服务发现文档](service-discovery.md#故障转移)。旧配置 `ASYNC` 仍可读取，后台重放已停用。

### ServerHandler 扩展

`ServerHandler` 是 Easy4j 二进制协议的自定义处理入口，适合定义不依赖 Java 服务接口的小型命令。调用方通过 `RpcRequest.serverHandler("命令名")` 设置处理器标识。服务端先执行请求过滤器，再按 `getPriority()` 从小到大检查 `support(...)`，由首个匹配的处理器执行 `handler(...)`。返回结果继续进入服务端响应阶段。找不到处理器时返回 `SERVER_HANDLER_NOT_FOUND_ERROR`。HTTP RPC 支持内置探活处理器 `easy4j.echo`，其他处理器返回 `UNSUPPORTED_OPERATION`。

```java
package com.example.rpc;

import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.domain.Transport;
import easy4j.infra.rpc.server.ServerHandler;

public class PingHandler implements ServerHandler {
    @Override
    public boolean support(RpcRequest request, Transport transport) {
        return request.matchHandler("demo.ping");
    }

    @Override
    public RpcResponse handler(RpcRequest request, Transport transport) {
        return RpcResponse.success(transport.getMsgId(), "pong");
    }
}
```

在服务端创建 `src/main/resources/META-INF/services/easy4j.infra.rpc.server.ServerHandler`，写入实现类全限定名。

```text
com.example.rpc.PingHandler
```

客户端用 Easy4j 地址发送命令请求，无需共享服务接口。

```java
import easy4j.infra.rpc.client.RpcClientFactory;
import easy4j.infra.rpc.domain.RpcRequest;
import easy4j.infra.rpc.domain.RpcResponse;
import easy4j.infra.rpc.utils.Host;

RpcRequest request = new RpcRequest();
request.serverHandler("demo.ping");

RpcResponse response = RpcClientFactory.getClient()
        .sendRequestSync(request, Host.of("easy4j://127.0.0.1:9898"));
```

处理器按 SPI 显式注册，和普通方法使用的 `@RpcService` 导出表是两个入口。处理器标识只用于分发。需要访问控制的命令应在服务端过滤器或处理器中校验调用方权限，并验证参数。

### 注册中心

[ej-registry](../ej-registry/README.md) 提供注册工厂、JDBC 轮询、Nacos Naming、订阅快照、策略读写与缓存。`ej-rpc` 依赖该模块，用 `IntegratedFactory` 接入宿主数据源和停机流程。RPC 负责服务导出、心跳、选址与调用。原有配置键、注册路径、表结构和 Nacos 分组继续有效。

直接使用过注册类型或工厂的应用需[更新 Java 导入和调用入口](../ej-registry/README.md#从旧版-rpc-迁移)。启动后可通过 `IntegratedFactory.getRegistry()` 访问当前注册客户端。Spring 和 JVM 停机流程会关闭 RPC 持有的工厂，业务调用不要单独关闭这个共享客户端。

- **JDBC** 是默认后端。使用 `registry-jdbc-url` 指定独立数据库，原来的 `registry-jdbc-username` 和 `registry-jdbc-password` 仍可补齐缺失的凭据。也可以复用 Spring `DataSource`。注册表首次启动时自动创建，已有 `sys_e4j_jdbc_reg_data` 表可以继续使用。
- **Nacos** 使用 Naming 服务。应用需引入 `com.alibaba.nacos:nacos-client`，本模块以 3.2.2 验证。节点注册为临时实例，治理配置写入独立的持久实例分组。Nacos 用原生订阅接收节点和策略变化，`check-period` 配置连接状态检查间隔，恢复连接后主动补拉。
- **NONE** 用于直连。提供者仍可启用 Easy4j 或 HTTP 监听。

应用启动已经配置 Nacos 时，切换注册后端只需 `easy4j.rpc.register-type=nacos`。下面的示例让 RPC 和其他模块共用启动连接。

```yaml
easy4j:
  nacos-url: "127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}"
  nacos-namespace: "项目的命名空间 ID"
  rpc:
    register-type: nacos
```

注册连接优先使用 `easy4j.rpc.registry-nacos.*`，缺少的分项从 `easy4j.nacos-discovery-*`、`easy4j.nacos-*` 依次继承。仅配置了 `easy4j.nacos-config-url` 时可复用配置中心连接。分组优先使用模块分组，其次为发现组、公共业务组，公共组为 `DEFAULT_GROUP` 时保留原 `EASY4J_RPC` 分组。切换到不同的独立地址时请同时设置认证信息，避免将启动凭据发送到其他集群。

如需使用独立的 Naming 集群，并启用 HTTP 与 Easy4j 双协议，可单独配置以下属性。

```properties
easy4j.rpc.register-type=nacos
easy4j.rpc.registry-nacos.server-addr=127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.rpc.registry-nacos.namespace=项目的命名空间 ID
easy4j.rpc.registry-nacos.group=EASY4J_RPC
easy4j.rpc.registry-nacos.check-period=5000
easy4j.rpc.server.protocols[0]=easy4j
easy4j.rpc.server.protocols[1]=http
easy4j.rpc.client.protocol=http
```

同一个 RPC 应用的提供者和消费者使用相同的 Nacos 命名空间 ID 和分组。治理配置使用 `<group>_POLICY`。运行 `ej-registry` 的 `NacosRegistryTest` 和 `ej-rpc` 的 `NacosRpcIntegrationTest` 时，环境变量 `EASY4J_TEST_NACOS` 也支持相同的连接简写。

使用独立 JDBC 注册库的 `application.properties`：

```properties
easy4j.rpc.register-type=jdbc
easy4j.rpc.registry-jdbc-url=jdbc:mysql://127.0.0.1:3306/easy4j_rpc@${RPC_JDBC_USERNAME}:${RPC_JDBC_PASSWORD}
easy4j.rpc.registry-jdbc-check-period=10000
```

复用 Spring `DataSource` 时，使用 `easy4j.data-source-url` 或保留 `spring.datasource.*` 配置应用数据源即可。轮询间隔使用毫秒，默认 `10000`。采用压测中的 1 秒间隔时，配置 `easy4j.rpc.registry-jdbc-check-period=1000`。

设置 `easy4j.disabled.db.autoddl=true` 后，JDBC 注册中心按 `none` 运行，不建表、不轮询、不上报心跳。跨进程调用可使用直连或 Nacos。内置 JDBC 监控也会停止自动采集和清理，应用自定义的指标存储仍可采集。

### 扩展协议

实现 `easy4j.infra.rpc.protocol.RpcProtocol` 并在 `META-INF/services/easy4j.infra.rpc.protocol.RpcProtocol` 中声明实现类。用 `name()` 返回唯一协议名，用 `match()` 判断连接首包并处理分段到达，用 `configureServer()` 安装 Netty 编解码器和请求处理器。客户端调用通过 `invoke()` 和 `sendAsync()` 进入协议实现，仍可复用 RPC 代理、注册发现、负载均衡和重试。

在服务端协议列表和消费者协议配置中填入该名称即可启用，也可以通过同名 URL scheme 直连。
