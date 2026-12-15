# Easy4j Schedule 调度 API

[模块文档](../../../README.md)介绍 `@Easy4jSchedule`、固定间隔初始化延时、`@Easy4jTaskHandler`、工作节点部署及执行历史。启动注解为 `@EnableEasy4jSchedule`。应用直接引入 `org.quartz-scheduler:quartz`。

## 运行时任务

在中心应用注入 `easy4j.infra.schedule.Easy4jScheduler`。任务名与分组构成 Quartz 的 `JobKey`。任务参数使用 `JobDataMap`，需要持久化时遵守 Quartz JobStore 的序列化规则。在 `JobInfo.setJobDataMap` 中设置默认值，`startJob(name, group, map)` 的同名键只覆盖本次触发。处理器通过 `TaskContext.getParameters()` 取得合并后的 JSON 对象快照。

| 入口 | 使用方式 |
| --- | --- |
| `scheduleJob(JobInfo)` | 注册或替换 Cron 周期任务，支持起止时间和时区 |
| `scheduleTempJob(JobInfo)` | 创建立即执行一次的临时任务 |
| `startJob(name, group)`、`startJob(name, group, map)` | 立即触发已登记任务，可传入本次参数 |
| `startJobNow(JobKey)`、`startJob(JobKey, map)` | 按完整任务键立即触发 |
| `pauseJob(name, group)`、`resumeJob(name, group)` | 暂停或恢复后续触发 |
| `checkJobExists(JobKey)`、`checkTriggerExists(TriggerKey)` | 检查任务或触发器是否存在 |
| `deleteJob(JobKey)`、`deleteJob(name, group)`、`stopAndRemoveJob(name, group)` | 删除任务和关联触发器，最后一个方法返回是否移除 |
| `isValidCronExpression(expression)` | 校验 Quartz 表达式 |
| `updateCronTrigger(name, group, expression)`、`replaceCronTrigger(TriggerKey, expression)` | 替换计划并保留暂停状态。显式设置了初始化延时的任务拒绝转为 Cron |
| `getRunningJobs()`、`getAllJobs()` | 查看本中心尚在执行的调度或所有任务计划，跨 Worker 的执行结果通过历史查询 |

动态定义使用 `JobInfo.setHandler("report.refresh").setDispatch(true)` 按名分发，或使用 `setJobClass(...)` 直接执行 Quartz 类任务。两者只能选一种。关闭分发的动态处理器任务需要本机提供同名处理器。

设置 `JobInfo.setWorkerOnly(true)` 时需同时指定分组、任务名、Handler 并开启分发。无节点时禁止中心回退，原始一次性触发器最多等待 `easy4j.schedule.timeout-millis`，周期任务仅拒绝本次触发。默认值为 `false`。

参见[调度架构图](../../../docs/architecture.svg)、[在注解方法内创建子任务并传参](../../../README.md#注解任务拆分并传参)和[启动读表按行创建 ONCE 或 CRON 任务](../../../README.md#启动读表并按行分发)。

## 执行和关闭

中心与 Worker 使用相同的 `easy4j.schedule.register-type`，默认 `JDBC`。切换到 `NACOS` 时引入 Nacos 客户端，可直接继承 Easy4j 启动 Nacos 配置。两种后端都由 `RegistryFactory.createNodeRegistry` 创建。

Quartz 默认通过 `Easy4jThreads` 创建 25 个平台工作线程，由调度器负责关闭。线程池选项位于 `spring.quartz.properties.org.quartz.threadPool`，包括 `threadCount`、`threadPriority`、`threadNamePrefix` 和 `makeThreadsDaemons`。Worker 执行池使用 `easy4j.schedule.worker-threads`，不参与 Quartz 触发器竞争。

调用 `easy4j.infra.schedule.history.JobLog.log(...)` 追加当前任务日志。中心通过 `JobHistory` 查询和清理本命名空间的历史。Spring 容器管理调度器、工作池、注册中心、异步队列和调度通信端点的生命周期。
