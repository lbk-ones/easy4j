---
name: job
description: 在 Easy4j 应用中使用 ej-schedule 注册、配置、验证或排查定时任务。覆盖 @Easy4jSchedule 类任务和方法级任务、分片调度与单片补跑、初始化延时、Handler 传参、JDBC 或 Nacos 节点注册、执行历史、重启刷新、集群并发和任务调度控制台。
---

# Easy4j 定时任务

先核对目标应用实际解析的 `ej-schedule`、`org.quartz-scheduler:quartz` 版本和启动 Profile。以下用法以本仓 Easy4j 2.1.7、Quartz 2.5.2 和 Java 17 源码为参考。应用直接添加 `org.quartz-scheduler:quartz` 核心运行时，无需额外的 Quartz Starter。`ej-schedule` 对 Quartz 的依赖为 `provided`。已有 Starter 管理依赖时沿用应用实际解析的版本。

## 选择任务入口

- 任务拥有独立类型，或者需要沿用 Quartz `Job` 生命周期时，阅读 [类任务](references/class-job.md)。
- 需要定时调用已有服务或组件的一个方法时，阅读 [方法级任务](references/method-job.md)。
- 动态创建任务、分发参数或配置 Worker 时，参阅[调度示例](../../../ej-modules/ej-schedule/README.md#动态创建任务和分发参数)。

导入 `easy4j.infra.schedule.EnableEasy4jSchedule`，在应用配置类上添加 `@EnableEasy4jSchedule`。默认扫描启用类所在包及子包，任务位于其他包时显式指定 `basePackages`。任务名与分组组成 Quartz `JobKey`。先核对已有键，避免发布时意外新增任务或遗留旧触发器。

## 配置与验证

应用配置前缀使用 `easy4j.schedule.*`。任务全局日志和重启清理分别由 `easy4j.schedule.print-log` 与 `easy4j.schedule.restart-check-delete` 控制，默认均开启。引擎配置继续使用 `spring.quartz.*`。

- 本仓版本设置 `easy4j.disabled.db.autoddl=true` 后，Easy4j 不初始化 Quartz 表，也不自动注册或启动 JDBC 任务。使用 `spring.quartz.job-store-type=memory` 时仍可注册并启动内存任务。

- `cron` 使用 Quartz 表达式，包含秒字段，`timeZone` 默认 `Asia/Shanghai`。`fixedRate` 使用正整数毫秒。配置中心键为 `<group>.<实际任务名>.cron`，有效的 Cron 配置优先于固定间隔。
- `allowConcurrent` 默认 `true`，沿用 Quartz 原有并发行为。设为 `false` 时，同一 `JobKey` 的不同触发串行执行，范围覆盖单节点的所有工作线程，也覆盖共享同一 JDBC JobStore 的同名 Quartz 集群。同一触发内的远程分片可并行。默认工作池的 `threadCount` 是整个调度器的容量。
- `restartRefresh` 默认 `true`，重启时同步已注册任务的调度配置。设置为 `false` 时沿用持久化定义。已经完成初次注册的任务可通过实际 `JobKey` 手动触发、暂停或恢复。
- JDBC 模式检查数据源、Quartz 表和调度器名称。调试单机任务时可使用 `spring.quartz.job-store-type=memory`，任务状态随进程结束。修改后使用应用正常启动入口验证注册和至少一次执行。未执行时依次检查扫描范围、实际任务键、调度器是否待机、触发器状态及下次触发时间。

## 分发与执行历史

任务声明使用 `@Easy4jSchedule`。仅正数 `fixedRate` 允许指定 `delay`，单位毫秒，表示启动到首次执行的初始化延时，不改变后续间隔。不能用 `delay` 代替一次性任务。运行时可使用 `JobInfo.setHandler(...).setDispatch(true)` 和 `Easy4jScheduler.scheduleTempJob` 或 `scheduleJob` 按名称注册任务。

- 中心默认 `easy4j.schedule.role=CENTER`，用 `dispatch=true, handler="report.refresh"` 开启分发。订阅 `<group>.<实际任务名>.dispatch` 和 `.handler`，删除覆盖恢复注解。关闭时执行原任务。
- 已有共享数据源时，中心无需调度配置，Worker 只需 `easy4j.schedule.role=WORKER`。无数据源地址的中心默认使用内存调度。两端使用 `@EnableEasy4jSchedule`。默认业务命名空间为 `easy4j-schedule`，未指定启动分组时 Nacos 的调度分组默认为 `EASY4J_SCHEDULE`。中心与 Worker 均默认监听 19010，同机冲突时给其中一端设置 `easy4j.schedule.port=19011`，显式为 0 时自动分配。启动日志提示连接方式。多网卡或容器环境按需配置对端可达的 `easy4j.schedule.host`。节点 ID 默认为主机地址和端口，需要保留停发策略时可指定稳定的 `easy4j.schedule.node-id`。只对可信内网开放调度端点及注册库。
- 两端的 `easy4j.schedule.register-type` 默认 `JDBC`。切换 Nacos 时均设置 `NACOS` 并引入 `com.alibaba.nacos:nacos-client`。连接、凭据、命名空间、分组继承 Easy4j 启动配置，优先服务发现，再用公共连接，仅有配置中心地址时复用该连接。模块专用 `easy4j.schedule.registry-nacos.*` 优先。使用不同地址时另配凭据。详见[配置示例](../../../ej-modules/ej-schedule/README.md#切换-worker-注册中心)。
- 两种后端的统一 `Registry` 都由 `RegistryFactory.createNodeRegistry` 创建，独立于 `easy4j.rpc.register-type`。Nacos Worker 可以不配置数据库。注册中心只负责发现和停发，执行历史仍由中心通过 `ej-db-access` ORM 写入。无库中心默认使用内存调度，无法查看持久历史。
- 用 `@Easy4jTaskHandler("report.refresh")` 标记无参方法、单个 `easy4j.infra.schedule.handler.TaskContext` 参数的方法，或实现 `TaskHandler` 的类。名称在本节点唯一。无可用节点时中心告警，优先执行本机同名处理器，否则调用原任务。远程同键串行等待回传或执行超时，超时不保证远端业务已停止。
- `easy4j.infra.schedule.history.JobLog.log("已完成")` 绑定当前业务线程。历史异步写入 `sys_his_job_detail`，默认保留 30 天，`easy4j.schedule.retention-days` 非正时不清理。队列拥塞、连接超时等可能丢失历史。停用自动建表后内置历史和 JDBC 注册停用。
- 控制台可查全局执行情况、历史参数与日志、工作节点压力和任务计数，可暂停或恢复单个节点的新分发、清除已过期的明细。普通分发任务在全部节点停发时会触发本机回退。要停掉业务请暂停任务。

## 给 Handler 传参

应用注入 `Easy4jScheduler`，动态定义使用 `JobInfo.setJobDataMap(...)` 提供默认值。以下示例在已有的 `report.daily-01` 上覆盖本次业务日期。

```java
import org.quartz.JobDataMap;

JobDataMap once = new JobDataMap();
once.put("date", "2026-12-16");
scheduler.startJob("daily-01", "report", once);
```

Handler 选择单个 `TaskContext` 参数的方法，通过 `task.getParameters().get("date")` 读取。本次参数按顶层键覆盖默认值，未指定的键沿用任务定义，下次触发仍使用原定义。远程和中心同名 Handler 都收到过滤框架路由键后的 JSON 快照，顶层 Map 只读。值应能序列化为 JSON，使用 JDBC JobStore 时还需满足 Quartz 序列化要求。参数会进入执行历史，避免传入凭据。

## 分片调度与单片补跑

先核对实际构件已提供 `easy4j.infra.schedule.ShardInfo` 及所用方法。同一批数据按稳定主键划分时用 `@Easy4jSchedule(shardCount = 4, ...)` 或动态 Handler 定义的 `JobInfo.setShardCount(4)`。当前源码范围 1 到 16,777,216，默认 1。升级所有中心、Worker 和控制台后再提高上限。需要独立任务键、时间和业务参数时，继续按下节创建子任务。

- 编号从 0 开始。原类或方法读取 `ShardInfo.current(context)`，具名 Handler 读取 `task.getShardInfo()`。可以用 `shard.matches(id)` 选择属于本片的数值键，或按 `shard.shardIndex()`、`shard.shardCount()` 在数据源侧划分范围。普通任务为 0 号、共 1 片。业务必须实现筛选，检查中心回退路径也遵守同一规则，避免重复处理全量数据。无参 Handler 不能执行多片。
- 按[数据布局选择算法](../../../ej-modules/ej-schedule/docs/shard-algorithms.md)。数值和字符串可用 `matches`，扩容时希望减少迁移可用 `matchesConsistent`，有范围索引时优先 `range(start, end)` 左闭右开，十六进制前缀使用 `hexPrefix()`，要求分片总数是 16 的幂。大批次应直接缩小源端查询范围，避免反复全量读取。
- 本机按编号依次执行，远程按容量并行。用注解 `allowConcurrent = false` 或动态处理器 `job.setAllowConcurrent(false)` 防止同键批次重叠，默认允许并发。各片流水独立，共享批次号。多分片不响应整批立即重试，部分受理后不自动重排。超时后远端可能仍在执行，补跑前先核对业务结果并做好幂等。
- 中心配置前缀为 `easy4j.schedule.`。每批在途上限 `shard-max-in-flight` 默认 128，仅确认未受理时额外重试 `shard-retry-limit` 次，默认 3 次，退避基准 `shard-retry-delay-millis` 默认 100 毫秒。连续未成功 `shard-failure-threshold` 默认 32 片后停止新派发，设 0 关闭保护。`shard-history-sample` 默认 1，可调大以降低成功流水写入量，单片补跑和失败终态仍提交。
- 「分片批次」可查看本中心的完整计数并停止后续派发，已受理的片继续收尾。最近 100 条结束记录仅存内存。长时间运行的任务用业务编号和分片编号保存断点，避免依赖历史采样或内存进度续扫。
- S3 通用桶没有固定前缀时，参考[全桶分片扫描与断点续扫](../../../ej-modules/ej-schedule/docs/s3-scan.md)。示例 `S3RangePlan` 按 UTF-8 字节序发布左开右闭的区间，`StartAfter` 从已提交末键之后继续。恢复时沿用原业务编号、计划与片数。只有固定对象集合才能保证全桶统计不重不漏，失败重试可能重读页面。持续写入且要求同一时点结果时，应改用固定版本完整清单。仅在对象布局确实为四位小写十六进制目录时才使用原前缀案例。
- 在「任务调度」点击分片数修改设置，1 表示关闭。新设置影响后续触发，重启刷新或重新注册可能覆盖。执行历史可查看同批分片。在手动触发中选单片会生成新批次，使用当前定义和本次传参，请核对原分片总数、数据范围及参数。参见[分片示例与限制](../../../ej-modules/ej-schedule/README.md#分片执行与控制台管理)。

## 在中心动态拆分和加载任务

- 父方法标注 `@Easy4jSchedule(dispatch = false, ...)`，仅在中心注入 `Easy4jScheduler`。从 `context.getMergedJobDataMap()` 读取本次覆盖，循环中每个子任务创建独立的 `JobDataMap`，显式放入批次、业务主键等参数。父任务完成只表示提交结束，子任务各自有独立流水。
- 仅限远端执行时，动态定义使用 `new JobInfo().setJobGroup(group).setJobName(name).setHandler(handler).setDispatch(true).setWorkerOnly(true).setJobDataMap(params)`。默认 `workerOnly=false` 允许中心回退。限制远端时，节点未上线、停发或明确拒绝会让原始一次性触发器按心跳间隔延后，最长等待 `easy4j.schedule.timeout-millis`，超时拒绝。Cron 和手工触发只拒绝本次，后续周期保留。受理结果不明时不重发。
- 启动读表使用中心专属组件，在调度器启动前按稳定主键分页加载。每行对应一个任务键。未完成 ONCE 使用 `scheduleTempJob(job)`，CRON 使用 `scheduleJob(job.setCronTab(expression))`。独占分组内按键刷新计划，完整读取成功后才清理已失效的旧键。不要用可能被清理的异步执行明细判断业务成功。
- Worker 以主键、ONCE 模式和完成标记为空作为更新条件，只有更新一行才执行业务。标记与业务结果必须同库同事务提交，失败回滚。重启仅补新增和未完成的 ONCE，外部副作用另用业务键去重。

参见[架构图与示例](../../../ej-modules/ej-schedule/README.md#调度架构)、[注解方法拆分](../../../ej-modules/ej-schedule/src/test/java/example/schedule/DailyReports.java)、[启动加载器](../../../ej-modules/ej-schedule/src/test/java/example/schedule/ReportPlanLoader.java)及 [Worker 事务](../../../ej-modules/ej-schedule/src/test/java/example/schedule/ReportHandler.java)。

## 从控制台操作

应用同时启用 `ej-console` 时，可在控制台进入「任务调度」查看任务、触发器、后续触发计划、当前节点运行中的执行和本进程指标。

- 手动触发可填 `{"date":"2026-12-16"}`。原调度入口通过 `context.getMergedJobDataMap()` 读取，具名 Handler 通过 `task.getParameters()` 读取。
- 修改 Cron 时选中具体触发器。已设置初始化延时的固定间隔触发器不支持改用 Cron。更新立即生效，注解的 `restartRefresh` 和配置中心覆盖仍影响重启时的规则。
- 取消操作向当前节点的指定触发实例发送中断。方法级任务需要响应线程中断，类任务应实现 Quartz `InterruptableJob` 并在 `interrupt()` 中通知自身退出。
