---
name: job
description: 在 Easy4j 应用中使用 ej-schedule 注册、配置、验证或排查定时任务。覆盖 @Easy4jSchedule 类任务和方法级任务、分片调度与单片补跑、初始化延时、Handler 传参、JDBC 或 Nacos 节点注册、执行历史、重启刷新、集群并发和任务调度控制台。
---

# Easy4j 定时任务

先核对目标应用实际解析的 `ej-schedule`、`org.quartz-scheduler:quartz` 版本和启动 Profile。以下用法以本仓 Easy4j 3.0.0、Quartz 2.5.2 和 Java 17 源码为参考。应用直接添加 `org.quartz-scheduler:quartz` 核心运行时，无需额外的 Quartz Starter。`ej-schedule` 对 Quartz 的依赖为 `provided`。已有 Starter 管理依赖时沿用应用实际解析的版本。

## 选择任务入口

- 任务拥有独立类型，或者需要沿用 Quartz `Job` 生命周期时，阅读 [类任务](references/class-job.md)。
- 需要定时调用已有服务或组件的一个方法时，阅读 [方法级任务](references/method-job.md)。
- 动态创建任务、分发参数或配置 Worker 时，参阅[调度示例](../../../ej-modules/ej-schedule/README.md#动态创建任务和分发参数)。

导入 `io.github.lbkones.schedule.EnableEasy4jSchedule`，在应用配置类上添加 `@EnableEasy4jSchedule`。默认扫描启用类所在包及子包，任务位于其他包时显式指定 `basePackages`。任务名与分组组成 Quartz `JobKey`。先核对已有键，避免发布时意外新增任务或遗留旧触发器。

## 配置与验证

应用配置前缀使用 `easy4j.schedule.*`。任务全局日志和重启清理分别由 `easy4j.schedule.print-log` 与 `easy4j.schedule.restart-check-delete` 控制，默认均开启。引擎配置继续使用 `spring.quartz.*`。

- 本仓版本设置 `easy4j.disabled.db.autoddl=true` 后，Easy4j 不初始化 Quartz 表，也不自动注册或启动 JDBC 任务。使用 `spring.quartz.job-store-type=memory` 时仍可注册并启动内存任务。

- `cron` 使用 Quartz 表达式，包含秒字段，`timeZone` 默认 `Asia/Shanghai`。`fixedRate` 使用正整数毫秒。配置中心键为 `<group>.<实际任务名>.cron`，有效的 Cron 配置优先于固定间隔。
- `allowConcurrent` 默认 `true`，沿用 Quartz 原有并发行为。设为 `false` 时，同一 `JobKey` 的不同触发串行执行，范围覆盖单节点的所有工作线程，也覆盖共享同一 JDBC JobStore 的同名 Quartz 集群。同一触发内的远程分片可并行。默认工作池的 `threadCount` 是整个调度器的容量。
- `restartRefresh` 默认 `true`，重启时同步已注册任务的调度配置。设置为 `false` 时沿用持久化定义。已经完成初次注册的任务可通过实际 `JobKey` 手动触发、暂停或恢复。
- JDBC 模式检查数据源、Quartz 表和调度器名称。调试单机任务时可使用 `spring.quartz.job-store-type=memory`，任务状态随进程结束。修改后使用应用正常启动入口验证注册和至少一次执行。未执行时依次检查扫描范围、实际任务键、调度器是否待机、触发器状态及下次触发时间。

## 分发与执行历史


- [中心与 Worker、JDBC/Nacos 注册、Handler 传参、执行历史](references/dispatch.md)。停发所有节点仍可能回退到本机，停止业务请暂停任务。

## 分片调度与单片补跑

- [分片算法、批次治理、单片补跑、S3 断点续扫](references/sharding.md)。业务须按片筛选，回退路径也要遵守。超时后远端可能仍在执行，补跑前核对结果与幂等性。

## 在中心动态拆分和加载任务

- [中心动态拆分、启动读表、控制台操作](references/dynamic.md)。
