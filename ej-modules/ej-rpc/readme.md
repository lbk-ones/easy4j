# ej-rpc

基于 Netty，默认使用 Easy4j 二进制协议，可同端口提供 HTTP/JSON。二进制协议支持 Kryo、Hessian 和 Jackson。**Kryo 编号按类名生成，提供者与消费者须一起升级。**

先看[快速开始](#快速开始)和[协议配置](#协议配置)。注册后可配置[服务治理](#服务治理)、[重试](#客户端超时与重试)和[监控](#rpc-指标采集与存储)。

## 快速开始

引入 `io.github.lbk-ones:ej-rpc:3.0.0` 并启用 `@EnableEasy4jRpc`，两端共享契约。默认端口 `9898`。有 Spring 数据源时默认用共享 JDBC 注册库发现实际端口。无注册库和宿主数据源时默认只直连或本地调用，显式选 `jdbc` 仍须可用数据库。

同机纯消费端直连配置如下。

```properties
easy4j.rpc.server.disabled=true
easy4j.rpc.client.host=127.0.0.1
```

端口冲突时调整 `easy4j.rpc.server.port` 和直连端的 `easy4j.rpc.client.port`。服务端设为 `0` 自动分配，启动日志提供实际地址、服务名和客户端配置。跨主机须用可达地址。

远程单播依次使用显式地址、`easy4j.rpc.reference.<服务名>.url`、`easy4j.rpc.client.host`。统一主机不参与广播与显式 `injvm`，使用服务发现时留空。

### 提供者

```java

import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcService;
import org.springframework.boot.SpringApplication;
import io.github.lbkones.base.starter.Easy4JStarter;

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

### 消费者

```java

import io.github.lbkones.rpc.integrated.spring.annotations.RpcProxy;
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

## 协议配置

`easy4j.rpc.server.protocols` 和 `easy4j.rpc.client.protocol` 默认 `easy4j`，序列化默认 `easy4j.rpc.serializable-type=KRYO`，可按引用覆盖。HTTP 固定 Jackson JSON。3.0.0 的 HTTP 和 Jackson 二进制协议使用 Jackson 3，`byte[]` 按 Base64 往返，提供者与消费者需一起升级。下例在同一端口启用双协议，`hello` 通过 HTTP 直连。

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

## 服务发现

消费者按服务名订阅实例，JDBC 轮询，Nacos Naming 推送。[选址、故障转移与压测](service-discovery.md)

## 服务注册

提供者可按应用或自定义服务名注册，定期上报心跳。无需共享 Java 接口的命令见 [ServerHandler 扩展](#serverhandler-扩展)。

## 服务调用

支持 Spring 代理、泛化、广播与直连。模块只依赖 `ej-context` 时，由宿主引入 `ej-rpc` 并启用 `@EnableEasy4jRpc`，容器刷新后可取得单播代理。连接由 RPC 容器回收。

```java
Easy4jRpcClient client = context.get(Easy4jRpcClient.class);
OrderApi orders = client.reference("orders", OrderApi.class);
```

注入的 `context` 为 `Easy4jContext`，接口位于 `io.github.lbkones.context.api.rpc`。关闭服务监听后仍可回调。通过 Java SPI `RpcPayloadTypes` 声明 DTO，双方保持相同契约。

`@RpcProxy(url = "...")` 或 `easy4j.rpc.reference.<服务名>.url` 支持 `http://`、`easy4j://`，旧式 `127.0.0.1:9898` 使用客户端默认协议。仅本机直连时设 `easy4j.rpc.server.bind-address=127.0.0.1`，默认通配监听。

### 按引用配置协议、版本和序列化

`@RpcProxy` 可指定 `protocol`、`serialization`、`version`。`@RpcService(version = "2.0.0")` 按版本导出，默认 `1.0.0`，精确匹配。URL 显式参数优先于注解默认值。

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

本地导出的服务名、版本、接口匹配且未指定远端协议或地址时走 `injvm`，也可显式指定 `injvm:///orders?version=2.0.0`。本地调用经过过滤链，跳过网络与序列化。用 `echo` 探测版本。

V1 报文头区分 `CALL_REQUEST`、`CALL_RESPONSE`、`CALL_ERROR`。请求携带服务版本、序列化器标识和 Maven 写入的 `ej-rpc` 版本。服务端通过 `easy4j.rpc.server.serializations` 限定可用序列化器。

### 调用失败与配置校验

- 初始化拒绝 URL 参数重复、scheme 与 `@RpcProxy.protocol` 并存、HTTP 指定非 Jackson 和 `injvm` 无匹配导出。
- 找不到实例时核对服务名、协议、版本和序列化器。`easy4j.rpc.client.check=false` 仅跳过 Spring 启动检查。
- 直连服务存在但缺少版本返回 `SERVICE_VERSION_NOT_FOUND`，提供者未启用指定序列化器返回 `UNSUPPORTED_SERIALIZATION`。

## 服务治理

按服务名和地址治理。`/e4j/node/<服务名>/<IP:端口>` 上报心跳、连接数、权重和协议，`/e4j/service/<服务名>/<IP:端口>` 持久化策略。Nacos 策略使用 `<group>_POLICY`。`register-type=none` 不读策略。

| 字段 | 生效方式 |
| --- | --- |
| `disabled` | 提供者上报后，消费者停止选用该实例。直连和在途请求不受影响。 |
| `weight` | 权重至少为 1，缺省用 `easy4j.rpc.server.weight`。 |
| `lbType` | 使用首个可用候选的算法，缺省用 `easy4j.rpc.lb-type`。建议同服务各实例保持一致。 |
| `invokeTimeOutMillis` | 该实例的传输阶段总超时，单位为毫秒，覆盖代理参数和全局配置。 |
| `invokeRetryMaxCount` | 该实例允许的额外重试次数，`0` 表示禁用自动重试。 |
| `retryType` | `BLOCK` 只在确认请求未发送且仍有预算时重试。服务发现调用最多切换一次，直连继续使用指定地址。旧值 `ASYNC` 不再触发后台重放。 |

`qps` 仅保存，限流和熔断由应用实现。以下算法只对[筛选后的实例](service-discovery.md#调用选址)生效。

| 算法 | 路由依据 |
| --- | --- |
| `ROUND_ROBIN` | 默认算法，在候选实例间轮询。 |
| `WEIGHT_ROUND_BING` | 平滑加权轮询，枚举值按此拼写填写。 |
| `RANDOM` | 在候选实例间随机选择。 |
| `LEAST_CONNECTIONS` | 选择最近一次心跳中连接数最少的实例，连接数随心跳刷新。 |
| `PERFORMANCE_BASED` | 使用平滑加权轮询，提供者根据系统 CPU 使用率调整上报权重。 |

### 配置示例

```properties
easy4j.rpc.lb-type=ROUND_ROBIN
easy4j.rpc.server.weight=1
easy4j.rpc.server.heart-info-report-fix-rate-milli=5000
# 可选，显式设置消费者判定心跳过期的阈值（毫秒）
# easy4j.rpc.server.heart-death-fix-rate-milli=20000
```

心跳默认每 5 秒一次，两端配置应一致。消费者按本地间隔计算过期阈值，JDBC 取两倍间隔加轮询周期，其余取三倍。

### 动态更新实例策略

注册中心启动后调用 `control(服务名, 实例地址, 更新回调)`，地址用注册中心中的 `IP:端口`。

```java
import io.github.lbkones.registry.RetryType;
import io.github.lbkones.registry.ServiceControl;
import io.github.lbkones.rpc.enums.LbType;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.utils.Host;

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

`host=null` 逐个更新现有实例，新实例按自身策略或默认值执行。至少更新一个且无异常才返回 `true`，`false` 可能已写入部分实例，需查日志。

本地立即刷新，其他进程通过 JDBC 轮询或 Nacos 订阅同步，单条缓存约 30 秒过期。禁用或改权重还需等待新心跳。摘流时确认消费者已停止选址再停服务。

## RPC 指标采集与存储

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

- 采集默认关闭。间隔取能整除 60 的正整数秒，同环境统一粒度和保留策略。失败批次有界重试。集中清理时其他节点设 `cleanup: false`。
- JDBC 用 `ej-db-access` 识别方言。`storage.url` 缺失凭据由 `storage.username`、`storage.password` 补齐。省略 URL 时复用唯一可选数据源。
- `DynamicDDL` 默认启动时建表，失败后采集时重试，复用已有表和复合键。预建表可设 `initialize-schema: false`，只授数据访问权限。`rpc_monitor_instance` 新表用 `DECIMAL(24,18)` 存 CPU、内存和磁盘使用率，旧浮点列可沿用，转换须单独迁移。
- 自定义 `RpcMetricStore` 按窗口和实例幂等写入不可变 `RpcMetricBatch`，管理结构、索引和保留策略。替换采集用 `RpcObserver` Bean。手动创建 `RpcMonitorCollector` 时用 `E4jRpcConfig.setObserver` 装配，由调用方关闭。

监控页面和独立查询数据源见 [ej-rpc-monitor](../ej-rpc-monitor/README.md)。

## RPC 过滤链

`RpcProxyFactory` 创建的代理、`@RpcProxy` 和泛化代理均执行客户端过滤链。`RpcClient.sendRequestSync(...)` 与 `sendRequestASync(...)` 直接发送，需过滤时用代理或 `RpcClientWrapper`。服务端过滤器环绕业务方法或 `ServerHandler`。

1. 用 `@Activate(group = ExecutorSide.CLIENT)`、`SERVER` 或 `ALL` 选端。无注解时读 `getExecutorSide()`，默认 `ALL`。`hasValue` 要求选链时所有键均有属性或附件值，依赖前序过滤器时在 `invoke` 中判断。
2. 请求按 `getPriority()` 升序执行。`chain.invoke(context)` 继续。先 `context.setRpcResponse(response)` 再 `context.interrupted()` 可跳过后续请求与响应回调。
3. `onResponse(...)` 同序执行，抛异常则终止。请求异常进入 `onError(...)`，默认记入上下文。客户端内置过滤器将失败响应转为异常。
4. 在内置附件过滤器前用 `context.setAttachment(key, value)` 写入，框架合并到 `RpcRequest`。服务端用 `context.getRpcRequest().takeAttachmentValue(key)` 读取。

示例为每次代理调用添加链路 ID。

```java
package com.example.rpc;

import io.github.lbkones.rpc.enums.ExecutorSide;
import io.github.lbkones.rpc.filter.Activate;
import io.github.lbkones.rpc.filter.RpcFilter;
import io.github.lbkones.rpc.filter.RpcFilterChain;
import io.github.lbkones.rpc.filter.RpcFilterContext;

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

在实现类所在模块创建 `src/main/resources/META-INF/services/io.github.lbkones.rpc.filter.RpcFilter`，每行填写一个实现类的全限定名。

```text
com.example.rpc.TraceIdFilter
```

## 客户端超时与重试

```yaml
easy4j:
  rpc:
    retry-type: BLOCK
    invoke-retry-max-count: 2
    client:
      connect-time-out-millis: 1000
      invoke-time-out-millis: 3000
```

- 超时和次数依次取实例策略、URL 或注解、全局配置。模式取实例策略或全局 `retry-type`。
- 选址后，建连、发送、等待和阻塞重试共用总预算。建连默认 500 毫秒，可用 `easy4j.rpc.client.connect-time-out-millis` 调整。
- 仅 `BLOCK` 且协议以 `RpcNotSentException` 确认未发送时重试。上例直连原址最多重试两次，服务发现最多切换一次。
- 业务失败、发送后断连、写入不明和响应超时均不自动重试。遇 `RpcOutcomeUnknownException` 或超时，写操作须先查业务单号或用服务端认可的幂等键重提。
- **异步调用**：`sendRequestASync` 只尝试一次，失败通过返回的 `ChannelFuture` 通知。Easy4j 的 Future 反映写入状态，HTTP 的 Future 等待响应交换结束。故障转移流程与实测结果见[服务发现文档](service-discovery.md#故障转移)。旧配置 `ASYNC` 仍可读取，后台重放已停用。

## ServerHandler 扩展

二进制协议用 `RpcRequest.serverHandler("命令名")` 分发命令。请求过滤后按 `getPriority()` 升序检查 `support(...)`，首个匹配者执行 `handler(...)`，结果进入响应阶段。无匹配返回 `SERVER_HANDLER_NOT_FOUND_ERROR`。HTTP 仅支持探活 `easy4j.echo`，其他返回 `UNSUPPORTED_OPERATION`。

```java
package com.example.rpc;

import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.server.ServerHandler;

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

在服务端创建 `src/main/resources/META-INF/services/io.github.lbkones.rpc.server.ServerHandler`，写入实现类全限定名。

```text
com.example.rpc.PingHandler
```

客户端用 Easy4j 地址发送命令请求，无需共享服务接口。

```java
import io.github.lbkones.rpc.client.RpcClientFactory;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.utils.Host;

RpcRequest request = new RpcRequest();
request.serverHandler("demo.ping");

RpcResponse response = RpcClientFactory.getClient()
        .sendRequestSync(request, Host.of("easy4j://127.0.0.1:9898"));
```

处理器按 SPI 显式注册，和普通方法使用的 `@RpcService` 导出表是两个入口。处理器标识只用于分发。需要访问控制的命令应在服务端过滤器或处理器中校验调用方权限，并验证参数。

## 注册中心

[ej-registry](../ej-registry/README.md) 负责注册、订阅与策略缓存。通过 `IntegratedFactory.getRegistry()` 取得共享客户端，由 Spring 或 JVM 停机流程关闭。旧调用见[迁移表](../ej-registry/README.md#从旧版-rpc-迁移)。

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

## 扩展协议

实现 `io.github.lbkones.rpc.protocol.RpcProtocol` 并在 `META-INF/services/io.github.lbkones.rpc.protocol.RpcProtocol` 中声明实现类。用 `name()` 返回唯一协议名，用 `match()` 判断连接首包并处理分段到达，用 `configureServer()` 安装 Netty 编解码器和请求处理器。客户端调用通过 `invoke()` 和 `sendAsync()` 进入协议实现，仍可复用 RPC 代理、注册发现、负载均衡和重试。

在服务端协议列表和消费者协议配置中填入该名称即可启用，也可以通过同名 URL scheme 直连。
