# ej-rpc 服务发现

[ej-registry](../ej-registry/README.md) 按服务名维护实例。消费者订阅快照，每次调用先筛选再选址。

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

`SpringIntegrated` 刷新时启动注册中心，导出 `@RpcService`，调用 `RpcServer.bind()`。名称依次取 `@RpcService.serviceName`、`easy4j.rpc.server.server-name`、`spring.application.name`。应用名也会注册，同址可有多个服务名。纯消费端设 `easy4j.rpc.server.disabled=true`。 [Spring 启动与服务导出](src/main/java/io/github/lbkones/rpc/integrated/spring/SpringIntegrated.java#L119) · [应用名配置](src/main/java/io/github/lbkones/rpc/config/E4jServerConfig.java#L64)

Netty 绑定后立即按实际端口注册 `/e4j/node/<服务名>/<IP:端口>`，默认每 5 秒更新心跳时间、协议、禁用标记、权重和连接数。 [端口绑定](src/main/java/io/github/lbkones/rpc/server/RpcServer.java#L286) · [心跳注册与注销](src/main/java/io/github/lbkones/rpc/server/DefaultServerNode.java#L373) · [心跳内容](src/main/java/io/github/lbkones/rpc/heart/NodeHeartbeatManager.java#L104)

正常退出时 JVM 钩子关闭容器或独立服务端、停止心跳并尝试注销。强制退出依赖 Nacos 临时实例回收和消费者过期判断。

## 消费方读取和更新实例

`DefaultServerNode` 首次查询时订阅并读取实例，后台更新完整快照，调用线程从本地筛选。读取失败时继续使用有效快照，仍检查心跳与本地摘除状态。

| 注册模式 | 变更来源 | 默认检查间隔 | 默认心跳过期阈值 |
| --- | --- | ---: | ---: |
| JDBC（默认） | 批量查询 `sys_e4j_jdbc_reg_data`，比较活跃订阅的快照 | 10 秒，可用 `easy4j.rpc.registry-jdbc-check-period=1000` 配置为 1 秒 | 20 秒，即两倍心跳间隔加轮询间隔 |
| Nacos 3.2.2 | 订阅 Naming 服务的实例推送，重连时补拉 | 5 秒，仅检查连接状态 | 15 秒，即三倍心跳间隔 |
| `NONE` | 关闭服务发现，远程调用使用显式地址 | — | — |

消费者可用 `easy4j.rpc.server.heart-death-fix-rate-milli` 覆盖过期阈值。JDBC 残留记录过期后不再参与选址。 [注册中心配置](readme.md#注册中心) · [JDBC 快照](../ej-registry/src/main/java/io/github/lbkones/registry/jdbc/JdbcRegistryStore.java) · [Nacos 快照](../ej-registry/src/main/java/io/github/lbkones/registry/nacos/NacosRegistry.java) · [心跳过期判断](src/main/java/io/github/lbkones/rpc/server/Node.java#L33)

## 调用选址

1. `@RpcProxy` 优先注入本地同类型 Bean。显式 `Host`、注解 `url` 或 `easy4j.rpc.reference.<服务名>.url` 直连，跳过筛选与负载均衡。 [代理注入](src/main/java/io/github/lbkones/rpc/integrated/spring/SpringIntegrated.java#L274) · [直连地址解析](src/main/java/io/github/lbkones/rpc/client/RpcClientWrapper.java#L103)
2. 排除过期、禁用、冷却中以及协议、版本、序列化不匹配的节点。默认 `easy4j` 协议，单播轮询，广播遍历。单播无候选抛出 `No available <协议> provider for <服务名>`。 [健康和协议判断](src/main/java/io/github/lbkones/rpc/server/Node.java#L33) · [负载均衡](src/main/java/io/github/lbkones/rpc/server/DefaultServerNode.java#L273) · [普通调用](src/main/java/io/github/lbkones/rpc/client/RpcClient.java#L307) · [广播调用](src/main/java/io/github/lbkones/rpc/client/RpcClient.java#L615)
3. `easy4j.rpc.client.check=true` 默认启动检查，缺实例则失败。设为 `false` 仅跳过启动检查。 [客户端默认配置](src/main/java/io/github/lbkones/rpc/config/E4jClientConfig.java#L11) · [启动检查](src/main/java/io/github/lbkones/rpc/integrated/spring/SpringIntegrated.java#L243)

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
- **故障转移耗时**从发起请求到备用实例成功响应。JDBC 发现保留故障节点，每个样本新建消费者并预热备用连接。强杀提供者模拟宕机，隔离容器丢弃 SYN 模拟建连黑洞。建连预算 500 毫秒，总预算 1,250 毫秒。
- **发送后无响应**使用测试端点读取业务帧但丢弃响应。前两次调用各自返回超时，第三次调用走备用节点。该场景统计从第一次调用到备用节点响应的总耗时，并核验原请求没有自动重放。

基准入口位于 [RpcDiscoveryBenchmark.java](src/test/java/io/github/lbkones/rpc/benchmark/RpcDiscoveryBenchmark.java)。使用模块测试类路径手动运行，模式为 `nacos <地址> <命名空间>`、`jdbc` 或 `failover <丢包地址> <端口>`。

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
