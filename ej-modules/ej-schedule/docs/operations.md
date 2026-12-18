# 调度部署与运维

[快速接入与架构](../README.md) · [任务开发](scheduling.md) · [分片批次](#分片批次) · [配置表](#配置表) · [联调验证](#验证)

## 节点部署

Quartz 触发后，`RoutingJob` 交给 `DispatchCenter`。中心通过 [ej-registry](../../ej-registry/README.md#按业务名管理节点) 查处理器，用 [ej-rpc](../../ej-rpc/readme.md) 分发并接收结果，无需业务 RPC 注解。

- `CENTER` 默认有主库地址用 JDBC，否则用内存。显式指定 JDBC 时连接失败报错。引擎用 `spring.quartz.*`。
- `easy4j.schedule.role=WORKER` 须与中心共用注册中心和业务命名空间，至少登记一个处理器。核对 `[Easy4j Schedule]` 日志中的角色、地址与处理器。
- 两端默认 19010，`easy4j.schedule.port=0` 自动分配。用 `easy4j.schedule.host` 公布可达地址。保持双向互通、时钟同步，仅向可信内网开放端点和注册库。
- 停发只影响后续请求。稳定且唯一的 `node-id` 可跨重启保留策略。正常关闭时停止接收和心跳、注销会话、等待工作池并排空队列。异常退出靠租约剔除。

### 切换 Worker 注册中心

默认 JDBC 使用共享数据源的 `sys_e4j_jdbc_reg_data`。两种后端都通过 `RegistryFactory.createNodeRegistry` 创建，独立于 `easy4j.rpc.register-type`。可提供名为 `scheduleRegistry` 的 `Registry` Bean 接管注册。

切换 Nacos 时两端引入 `com.alibaba.nacos:nacos-client`，本仓测试版本为 3.2.2。已有 Easy4j Nacos 启动连接时，两端增加以下配置并重启。

```properties
easy4j.schedule.register-type=NACOS
```

连接依次取 `easy4j.nacos-discovery-url`、`easy4j.nacos-url`、`easy4j.nacos-config-url`，继承启动时的认证、命名空间和分组。显式填写的 `easy4j.schedule.registry-nacos.*` 优先，使用独立地址时单独配置凭据。Nacos 命名空间 ID、分组和调度业务域 `easy4j.schedule.namespace` 在两端都要对应。

Worker 在 Nacos 发布临时实例，并附带处理器和负载信息。停发策略使用 `<group>_POLICY` 分组，中心需要读写权限。Nacos Worker 可不配数据源。中心的执行历史和 Quartz JobStore 仍按中心自己的存储配置决定。

## 分发、并发和失败

| 定义 | 开始分发时没有可用节点 |
| --- | --- |
| 注解任务 `dispatch=false` | 不查询节点，直接执行中心原方法或任务类 |
| 注解任务 `dispatch=true` | 中心告警并优先执行本机同名处理器，缺失时执行原方法或任务类 |
| 动态 Handler `dispatch=true` | 默认回退到中心同名处理器，找不到则失败 |
| 动态 Handler 另设 `workerOnly=true` | 禁止本机执行。原始一次性触发器可限时延后，周期任务和手动触发只拒绝本次 |

`workerOnly` 须指定任务名、分组与处理器。注册中心可用且所有片都确定未受理时，节点未上线、全部停发、明确拒绝或请求未发出可按 `heartbeat-millis` 重排原始一次性触发器，不阻塞线程。超过 `timeout-millis` 或未配置注册中心则拒绝，查询失败按故障处理。

中心按心跳和未完成调用量优先选低负载节点，同等压力轮转。仅明确拒绝或确定未发出时换节点。受理状态不明则等待回传或超时。**超时后远端可能仍在执行。**

未分片并发任务受理后释放 Quartz 线程。注解 `allowConcurrent=false`、动态 `job.setAllowConcurrent(false)` 或原类 `@DisallowConcurrentExecution` 串行化同一 `JobKey`，覆盖共享 JDBC JobStore 的同名集群。串行任务和分片批次持有线程至结束。`spring.quartz.properties.org.quartz.threadPool.threadCount` 默认 25。

## 分片批次

启用多片前先升级中心、Worker 和控制台，旧版 Worker 不接收分片任务。所有入口都要按[相同规则](shard-algorithms.md)读取本片数据。原任务从 `ShardInfo.current(context)` 获取快照，Handler 使用 `task.getShardInfo()`。无参处理器无法识别多片，执行前会被拒绝。

1. 每次触发冻结路由、总片数和业务参数。中心按需生成编号，同批共享批次号，每片有独立的流水号和日志。本机在同一个 Quartz 线程上依次执行，原类和方法共用本次实例及上下文。远程同一批内可并行。
2. 远程在途数受批次、中心和 Worker 三方的容量限制。中心按完成顺序补位，以心跳间隔和 1 秒中的较短值为间隔刷新候选节点，注册库缓存仍可能造成短暂延迟。
3. 全部明确拒绝、请求确定未发出或回传超时时，并发目标减半，最低为 1。连续成功后逐步恢复。只对确认未受理的分片退避重试，共用原流水号和时限。业务异常不重发，也不单独降低并发上限。
4. 连续失败、最终拒绝和超时达到阈值后停止领取，已受理的片继续收尾。没有兼容节点且重试用尽时停止后续派发。整批启动失败时只为首片写入失败明细，其余计入未派发。多片任务不会因 Quartz 立即重试指令而重放整批。
5. 进程重启会丢失内存游标。长任务用稳定的业务号及分片号持久化断点，在业务事务中记录完成状态，外部副作用按业务键去重。参见 [S3 对象盘点与断点续扫](s3-scan.md)。

### 控制台与指标

[控制台](../../ej-console/README.md)「分片批次」保留本中心活动批次及最近 100 个结束批次。停止派发只影响当前批次，停止后续周期须暂停任务。单片补跑沿用当前定义和新参数，先核实原片数、范围与业务结果。

控制台页面为 `#/schedule`，以下接口均使用 `/api/schedule` 前缀。写操作通过已认证的同源 JSON 请求提交。

| 接口 | 用途 |
| --- | --- |
| `GET /shard-batches` | 查询本中心活动和最近批次 |
| `POST /shard-stop` | 以 `{"batchId":"实际批次号"}` 停止领取新片 |
| `POST /shards` | 提交任务键 `job`、原值 `expectedShardCount` 和新值 `shardCount` |
| `POST /trigger` | 提交任务键和可选 `parameters`。补跑单片时带上 `shardIndex` 和 `expectedShardCount` |
| `GET /history?batchId=…` | 精确查询同批已入库明细，按分片编号排列 |

`MetricsFactory` 按进程累计 `easy4j.schedule.shard.success`、`.error`、`.retry` 和 `.skipped`。错误合并失败、拒绝和超时，未派发数在批次结束时累计。分片指标不附加批次号、分片编号或节点标签。普通任务执行指标前缀为 `easy4j.schedule.job.exe`。

### 执行历史

中心通过 `ej-db-access` ORM 维护 `sys_his_job_detail`，以命名空间和流水号关联开始、接收和结束事件。状态包括 `RUNNING`、`SUCCESS`、`FAILED`、`REJECTED`、`TIMEOUT`。首个终态生效，迟到的开始事件不会覆盖终态。实际耗时由执行端的单调时钟测量。

升级时 `DynamicDDL` 为旧表增加可空列 `batch_id`、`shard_index`、`shard_count`。新建表包含批次索引，旧表可按需为 `(namespace_id, batch_id, shard_index)` 补充索引。`easy4j.disabled.db.autoddl=true` 时默认 JDBC 调度、内置 JDBC 注册和历史存储均停用，内存调度仍可运行。

Worker 在后台回传明细。队列满时，分片终态在工作线程同步回传，遇到通信异常可重传一次相同结果。中心批量异步写入，拥塞、进程退出或后台故障仍可能丢失明细。历史统计只反映已入库记录，批次统计不受采样影响。

`JobLog.log(...)` 只绑定当前业务线程。参数和日志分别最多保留 32,768 和 16,384 个 UTF-16 代码单元，不要记录凭据。中心每 1 到 60 秒检查未结束流水。启动约一分钟后首次清理，之后每小时按结束时间删除过期记录，手工清理也遵循当前命名空间及保留期。

## 配置表

以下属性使用 `easy4j.schedule.` 前缀，默认值见 [ScheduleProperties](../../ej-base/src/main/java/io/github/lbkones/base/properties/ScheduleProperties.java)。

| 属性 | 默认值 | 说明 |
| --- | --- | --- |
| `role` | `CENTER` | 中心调度或 `WORKER` 执行 |
| `register-type` | `JDBC` | 启动时选择 JDBC 或 NACOS |
| `registry-nacos.group` | `EASY4J_SCHEDULE` | 未指定启动分组时的调度组 |
| `registry-nacos.check-period` / `connect-timeout` | 5000 / 10000 | Naming 连接检查周期和启动超时，毫秒 |
| `namespace` | `easy4j-schedule` | 注册、历史、统计和清理的隔离边界 |
| `node-id` | 空 | 默认按节点地址和端口生成 |
| `host` / `port` | 本机地址 / 19010 | 公布地址及端口，端口 0 自动分配 |
| `print-log` | true | 任务起止日志，也可对单个任务禁用 |
| `restart-check-delete` | true | 启动时清理已撤销注解任务的触发器 |
| `heartbeat-millis` | 5000 | 心跳间隔，毫秒，租期为三个周期 |
| `worker-threads` | 32 | 工作池最大并发，满载明确拒绝 |
| `rpc-timeout-millis` | 3000 | 单次受理和回传的通信超时，毫秒 |
| `timeout-millis` | 1800000 | 分发后等候回传、历史超时及仅限 Worker 一次性任务的等待上限，毫秒 |
| `max-pending` | 65536 | 每个中心同时等待回传的流水上限 |
| `shard-max-in-flight` | 128 | 单个远程批次的在途上限，1 至 4096 |
| `shard-retry-limit` | 3 | 明确未受理后额外重试的轮数，0 至 10，0 关闭 |
| `shard-retry-delay-millis` | 100 | 退避基数，1 至 5000 毫秒。每轮翻倍并限制在 5000 毫秒以内，在半值至满值间随机等待 |
| `shard-failure-threshold` | 32 | 按完成顺序连续未成功的停止阈值，0 关闭 |
| `shard-history-sample` | 1 | 正整数。编号能被该值整除时保留常规明细，异常终态和单片补跑始终尝试写入 |
| `queue-capacity` | 8192 | 每端异步明细队列的容量 |
| `retention-days` | 30 | 从结束时间计算的保留天数，非正值禁用自动和手动清理 |

## 验证

仓库根目录使用 Java 17 和 Maven。[H2 双 Worker 测试](../src/test/java/io/github/lbkones/schedule/ScheduleShardingTest.java)覆盖回传丢失、停发和补跑，[游标测试](../src/test/java/io/github/lbkones/schedule/dispatch/ShardBatchTest.java)结算一百万片。

```shell
mvn -pl :ej-schedule -am test "-Dtest=*Schedule*Test,Dispatch*Test,JobHistoryTest,Shard*Test,S3Scan*Test,JdbcNodeRegistryTest,NacosNodeRegistryTest,RegistryShutdownTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

### 真实注册中心与数据库联调

使用独立空测试库和 Nacos 测试实例。联调会创建注册表、Quartz 表和历史表并保留明细。避免连接业务库。测试依赖已包含所需 JDBC 驱动和 Nacos 客户端。

| 环境变量 | 用途 |
| --- | --- |
| `EASY4J_TEST_MYSQL_URL`、`EASY4J_TEST_MYSQL_USER`、`EASY4J_TEST_MYSQL_PASSWORD` | MySQL JDBC 地址和账号 |
| `EASY4J_TEST_POSTGRES_URL`、`EASY4J_TEST_POSTGRES_USER`、`EASY4J_TEST_POSTGRES_PASSWORD` | PostgreSQL JDBC 地址和账号 |
| `EASY4J_TEST_NACOS` | Naming 地址，如 `127.0.0.1:8848`。容器部署时同时映射客户端 gRPC 端口，宿主机端口相差 1000 |

```shell
mvn -pl :ej-schedule -am test "-Dtest=JdbcDatabaseRegistryTest,NacosRegistryTest,NacosRpcIntegrationTest,DispatchBackendTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

[DispatchBackendTest](../src/test/java/io/github/lbkones/schedule/DispatchBackendTest.java) 分别在两个数据库上验证 JDBC 和 Nacos 注册，共四种组合。通过真实回环 RPC 检查单次参数、节点停发、本机回退、恢复分发、回传写库和节点注销。缺少环境变量时会跳过相应组合。
