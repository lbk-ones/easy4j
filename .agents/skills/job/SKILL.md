---
name: job
description: 在 Easy4j 应用中使用 ej-quartz 注册、配置、验证或排查定时任务。覆盖 @Easy4jQzJob 类任务和方法级任务、Cron 与固定间隔、重启刷新、集群并发和 QRTZ任务调度控制台。
---

# Easy4j 定时任务

先核对目标应用实际解析的 `ej-quartz`、`org.quartz-scheduler:quartz` 版本和启动 Profile。以下用法以本仓 Easy4j 2.1.7、Quartz 2.5.2 和 Java 17 源码为参考。应用需要引入 Quartz 运行时，`ej-quartz` 对 Quartz 的依赖为 `provided`。已有 Starter 管理依赖时沿用应用实际解析的版本。

## 选择任务入口

- 任务拥有独立类型，或者需要沿用 Quartz `Job` 生命周期时，阅读 [类任务](references/class-job.md)。
- 需要定时调用已有服务或组件的一个方法时，阅读 [方法级任务](references/method-job.md)。

在应用配置类上添加 `@EnableEasy4jQzJobs`。默认扫描启用类所在包及子包，任务位于其他包时显式指定 `basePackages`。任务名与分组组成 Quartz `JobKey`。先核对已有键，避免发布时意外新增任务或遗留旧触发器。

## 配置与验证

- 本仓版本设置 `easy4j.disabled.db.autoddl=true` 后，Easy4j 不初始化 Quartz 表，也不自动注册或启动 JDBC 任务。使用 `spring.quartz.job-store-type=memory` 时仍可注册并启动内存任务。

- `cron` 使用 Quartz 表达式，包含秒字段，`timeZone` 默认 `Asia/Shanghai`。`fixedRate` 使用正整数毫秒。配置中心键为 `<group>.<实际任务名>.cron`，有效的 Cron 配置优先于固定间隔。
- `allowConcurrent` 默认 `true`，沿用 Quartz 原有并发行为。设为 `false` 时，同一 `JobKey` 串行执行，范围覆盖单节点的所有工作线程，也覆盖共享同一 JDBC JobStore 的同名 Quartz 集群。每次触发只执行一份。默认工作池的 `threadCount` 是整个调度器的容量。
- `restartRefresh` 默认 `true`，重启时同步已注册任务的调度配置。设置为 `false` 时沿用持久化定义。已经完成初次注册的任务可通过实际 `JobKey` 手动触发、暂停或恢复。
- JDBC 模式检查数据源、Quartz 表和调度器名称。调试单机任务时可使用 `spring.quartz.job-store-type=memory`，任务状态随进程结束。修改后使用应用正常启动入口验证注册和至少一次执行。未执行时依次检查扫描范围、实际任务键、调度器是否待机、触发器状态及下次触发时间。

## 从控制台操作

应用同时启用 `ej-console` 时，可在控制台进入「QRTZ任务调度」查看任务、触发器、后续触发计划、当前节点运行中的执行和本进程指标。

- 手动触发支持 JSON 对象。通过 `context.getMergedJobDataMap()` 读取本次传入的业务参数。
- 修改 Cron 时选中具体触发器。更新立即生效，注解的 `restartRefresh` 和配置中心覆盖仍影响重启时的规则。
- 取消操作向当前节点的指定触发实例发送中断。方法级任务需要响应线程中断，类任务应实现 Quartz `InterruptableJob` 并在 `interrupt()` 中通知自身退出。
