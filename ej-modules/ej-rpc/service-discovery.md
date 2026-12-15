# ej-rpc 服务发现

`ej-rpc` 通过 [ej-registry](../ej-registry/README.md) 按**服务名**发现实例。提供方绑定端口后，把实例地址和心跳写入注册中心。消费方按服务名加载并缓存实例列表，每次调用从心跳未过期、未禁用且支持当前协议的实例中选址。

```mermaid
flowchart LR
    A["提供方绑定端口"] --> B["定期上报实例心跳"]
    B --> C["注册中心"]
    D["消费方按服务名查询"] --> E["读取本地节点缓存"]
    C -->|"缓存未命中时同步读取"| E
    C --> F["JDBC 轮询 / Nacos 推送"]
    F -->|"发布完整快照"| E
    E --> G["筛选可用实例"]
    G --> H["负载均衡并调用"]
```

## 提供方注册

Spring 容器刷新时，`SpringIntegrated` 启动注册中心，导出 `@RpcService`，再调用 `RpcServer.bind()`。导出的服务取 `@RpcService.serviceName`，留空时取 `easy4j.rpc.server.server-name`，后者再回退到 `spring.application.name`。配置了应用名时，服务端也会注册该名称，同一个地址可以出现在多个服务名下。设置 `easy4j.rpc.server.disabled=true` 可以只启动消费端。 [Spring 启动与服务导出](src/main/java/easy4j/infra/rpc/integrated/spring/SpringIntegrated.java#L119) · [应用名配置](src/main/java/easy4j/infra/rpc/config/E4jServerConfig.java#L64)

Netty 绑定成功后，以实际绑定端口注册 `/e4j/node/<服务名>/<IP:端口>`。监听端口就绪后立即尝试首次注册，之后默认每 5 秒上报一次，更新上报时间、支持的协议、禁用标记、权重和连接数。正常关闭时停止上报并删除节点。 [端口绑定](src/main/java/easy4j/infra/rpc/server/RpcServer.java#L286) · [心跳注册与注销](src/main/java/easy4j/infra/rpc/server/DefaultServerNode.java#L373) · [心跳内容](src/main/java/easy4j/infra/rpc/heart/NodeHeartbeatManager.java#L104)

进程正常退出时，`ej-rpc` 的 JVM 停机钩子关闭 Spring 容器或独立 RPC 服务端，停止心跳并尝试注销节点。强制终止进程时，由 Nacos 临时实例机制和消费者心跳过期判断兜底。

## 消费方读取和更新实例

首次查询某个服务时，`DefaultServerNode` 建立订阅并读取当前实例。后续变更在后台更新完整快照，调用线程直接从本地快照筛选。注册中心读取失败时，在本地快照有效期内继续按心跳和本地摘除状态筛选。首次读取、成员变化和重复心跳分别通过 `loadNodes` 和订阅变更日志定位。

| 注册模式 | 变更来源 | 默认检查间隔 | 默认心跳过期阈值 |
| --- | --- | ---: | ---: |
| JDBC（默认） | 批量查询 `sys_e4j_jdbc_reg_data`，比较活跃订阅的快照 | 10 秒，可用 `easy4j.rpc.registry-jdbc-check-period=1000` 配置为 1 秒 | 20 秒，即两倍心跳间隔加轮询间隔 |
| Nacos 3.2.2 | 订阅 Naming 服务的实例推送，重连时补拉 | 5 秒，仅检查连接状态 | 15 秒，即三倍心跳间隔 |
| `NONE` | 关闭服务发现，远程调用使用显式地址 | — | — |

过期判断使用消费者本地配置，可以通过 `easy4j.rpc.server.heart-death-fix-rate-milli` 覆盖。JDBC 提供方异常退出后，即使数据库中仍有节点记录，消费者也会在选址时排除心跳已过期的实例。 [注册中心配置](readme.md#注册中心) · [JDBC 快照](../ej-registry/src/main/java/easy4j/infra/registry/jdbc/JdbcRegistryStore.java) · [Nacos 快照](../ej-registry/src/main/java/easy4j/infra/registry/nacos/NacosRegistry.java) · [心跳过期判断](src/main/java/easy4j/infra/rpc/server/Node.java#L33)

## 调用选址

1. **先解析本地调用和直连。** `@RpcProxy` 优先注入能按接口类型取得的本地 Bean。进入远程代理后，显式 `Host`、注解的 `url` 或 `easy4j.rpc.reference.<服务名>.url` 可直接确定目标，跳过实例筛选和负载均衡。 [代理注入](src/main/java/easy4j/infra/rpc/integrated/spring/SpringIntegrated.java#L274) · [直连地址解析](src/main/java/easy4j/infra/rpc/client/RpcClientWrapper.java#L103)
2. **按服务名筛选，再选址。** 消费端排除心跳过期、已禁用、能力不匹配和处于本地冷却期的节点。能力包括协议、目标服务版本和实际使用的序列化方式。默认协议为 `easy4j`。普通调用默认轮询选一个实例，广播遍历全部可用实例。普通调用没有候选时抛出 `No available <协议> provider for <服务名>`。 [健康和协议判断](src/main/java/easy4j/infra/rpc/server/Node.java#L33) · [负载均衡](src/main/java/easy4j/infra/rpc/server/DefaultServerNode.java#L273) · [普通调用](src/main/java/easy4j/infra/rpc/client/RpcClient.java#L307) · [广播调用](src/main/java/easy4j/infra/rpc/client/RpcClient.java#L615)
3. **启动时检查远程引用。** `easy4j.rpc.client.check` 默认为 `true`。Spring 在启动时检查需要发现的远程引用，缺少可用实例会导致启动失败。设为 `false` 只跳过启动检查，实际调用仍会执行服务发现。 [客户端默认配置](src/main/java/easy4j/infra/rpc/config/E4jClientConfig.java#L11) · [启动检查](src/main/java/easy4j/infra/rpc/integrated/spring/SpringIntegrated.java#L243)

## 故障转移

服务发现调用遇到明确尚未发送的连接失败时，`BLOCK` 模式下最多换一个候选实例，两次尝试共用调用总预算。直连使用 URL 指定的地址。默认建连预算为 500 毫秒。

消费者会在连接失败或结果未知时临时摘除实例，连续两次响应超时也会触发摘除。摘除状态按服务、协议、地址和提供者启动时间隔离。冷却 2 秒后，仅一个线程可通过内置 `echo` 探测该实例，探测成功后恢复选址。已发出的请求保留原调用结果或异常。

### 排查日志

| 日志 | 用途 |
| --- | --- |
| `loadNodes` | 查看服务路径、注册后端、快照来源、实例数与加载耗时。常见来源为 `READ`、`POLL`、`PUSH`、`RECONNECT` 和 JDBC 空候选时的 `EMPTY_READ`。 |
| `RPC node subscription` | 查看实例的 `ADD`、`UPDATE`、`REMOVE` 事件。例行心跳更新使用 `DEBUG`。 |
| `RPC failover` | 查看服务版本、协议、序列化方式和切换前后的地址。 |


## 本地压测

### 环境和口径

- 使用 Docker Desktop 的隔离 Linux 网络，消费者与提供者基准使用 JDK 21，消费者容器限制为 4 个 CPU。注册后端分别为独立的 Nacos 3.2.2 服务和 H2 内存库。每个场景 6 个并发采样任务，预热样本不计入统计，P99 采用最近秩法。
- **发现耗时**从实例写入注册中心返回开始，到消费者已订阅的节点列表首次可选为止。采样查询间隔约 5 毫秒。Nacos 连接状态检查周期设为 60 秒，实例变化由 Naming 推送驱动。JDBC 轮询周期设为 1 秒。
- **故障转移耗时**从消费者发起请求开始，到收到备用实例的成功响应为止。备用连接先预热，故障节点继续保留在发现列表中。故障转移场景使用 JDBC 发现，每个样本使用新建消费者，避免继承前一个样本的摘除状态。宕机场景强制终止独立 Java 提供者进程，建连黑洞使用隔离容器的防火墙丢弃 SYN。建连预算 500 毫秒，总调用预算 1,250 毫秒。整次调用耗时包含备用节点成功响应，比仅计故障增加耗时更严格。
- **发送后无响应**使用测试端点读取业务帧但丢弃响应。前两次调用各自返回超时，第三次调用走备用节点。该场景统计从第一次调用到备用节点响应的总耗时，并核验原请求没有自动重放。

基准入口位于 [RpcDiscoveryBenchmark.java](src/test/java/easy4j/infra/rpc/benchmark/RpcDiscoveryBenchmark.java)。使用模块测试类路径手动运行，模式为 `nacos <地址> <命名空间>`、`jdbc` 或 `failover <丢包地址> <端口>`。

### 结果

2026 年 12 月 8 日，本地测试每项统计 120 个样本。耗时单位为毫秒。

| 场景 | P50 | P95 | P99 | 最大值 | 目标与结论 |
| --- | ---: | ---: | ---: | ---: | --- |
| Nacos 3.2.2 推送发现新节点 | 560.90 | 598.54 | **605.13** | 606.40 | P99 < 1,000，达标 |
| JDBC 1 秒轮询发现新节点 | 499.95 | 898.88 | **954.13** | 954.56 | P99 < 2,000，达标 |
| 提供者进程被强制终止后切换 | 1.47 | 26.96 | **38.85** | 42.17 | P99 < 1,000，达标 |
| 建连阶段丢弃 TCP SYN 后切换 | 502.73 | 504.62 | **508.18** | 508.32 | P99 < 1,000，达标 |
| 请求已发出但响应被丢弃，后续请求切换 | 2,502.51 | 2,503.75 | **2,504.19** | 2,504.28 | 自动重放 0 次，达标 |

发送后无响应的 P99 包含两次各 1,250 毫秒的响应等待，适用零自动重放的验收条件。测试端点共收到 252 个主动发出的业务帧，其中 12 个为预热帧。此结果用于上述本地拓扑的性能回归。
