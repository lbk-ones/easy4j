# 调度任务开发

[快速接入](../README.md#接入) · [控制台分片](../README.md#分片执行与控制台管理) · [分片算法](shard-algorithms.md) · [节点部署与运行策略](operations.md)

## 声明调度与处理器

`@EnableEasy4jSchedule` 默认扫描启用类所在包及子包，跨包时指定 `basePackages`。中心扫描任务及处理器，Worker 只登记处理器。业务组件由 Spring 管理，处理器应能安全地被多个线程并发调用。

| 入口 | 约定 |
| --- | --- |
| 类任务 | 实现 `org.quartz.Job` 或继承 `AbstractEasy4jJob`。`@Easy4jSchedule` 未填 `name` 时使用类简单名 |
| 方法任务 | 必填 `name`，接收一个 `JobExecutionContext`。实际任务名依次拼接类简单名、下划线、方法名和注解名 |
| 具名处理器 | `@Easy4jTaskHandler` 标在实现 `TaskHandler` 的类或接收一个 `TaskContext` 的方法上。非分片任务还可使用无参方法 |
| 任务键 | `JobKey` 由实际任务名和分组决定，默认分组为 `DEFAULT`。接入前先核对已有定义，避免意外替换任务 |

处理器名称区分大小写，长度为 1 至 256 个字符，每个节点内唯一。注解任务开启 `dispatch` 且未指定 `handler` 时，按实际任务名查找。Worker 只调用已经登记的处理器。正常返回表示成功，抛出异常表示失败。

### 时间规则

- `fixedRate` 使用正整数毫秒。`delay` 默认为 -1，显式指定非负毫秒时只延迟固定间隔任务的首次执行。手动触发无需等待。启动刷新会重算首次触发时间并保留暂停状态。
- Quartz Cron 包含秒字段，时区默认 `Asia/Shanghai`。未指定 `delay` 时，Cron 优先于固定间隔。设置过初始化延时的任务不能与 Cron 共用，也不能从控制台或配置中心改为 Cron。
- `restartRefresh=true` 时重启按注解同步定义和计划。若要在 JDBC 中沿用已保存的计划，可设置 `restartRefresh=false`。内存模式的任务会随进程退出而丢失。

### 热更新

注解任务订阅 `<分组>.<实际任务名>.dispatch`、`.handler` 和 `.cron`。以[接入示例](../README.md#接入)中的方法为例，配置中心可写入以下键。

```properties
order.OrderTasks_rundaily.dispatch=true
order.OrderTasks_rundaily.handler=order.scan
```

删除分发或处理器覆盖后恢复注解声明，已经开始的批次继续使用原路由。示例设置了 `delay`，要切换为 Cron 请先在代码中移除延时。动态定义直接从 Quartz 读取，更新时由业务重新注册。

## 动态创建任务和分发参数

在中心服务注入 `easy4j.infra.schedule.Easy4jScheduler`，下面使用变量 `scheduler`。使用 `easy4j.infra.schedule.JobInfo` 和 `org.quartz.JobDataMap`，在可抛出 `SchedulerException` 及 `UnrecognizedTimeZoneException` 的方法体内注册周期任务。

```java
var defaults = new JobDataMap();
defaults.put("date", "2026-12-15");
defaults.put("region", "east");
var job = new JobInfo()
        .setJobName("daily-01")
        .setJobGroup("report")
        .setHandler("report.refresh")
        .setDispatch(true)
        .setWorkerOnly(true)
        .setAllowConcurrent(false)
        .setShardCount(4)
        .setJobDataMap(defaults)
        .setCronTab("0 0 8 * * ?");
scheduler.scheduleJob(job);

var once = new JobDataMap();
once.put("date", "2026-12-16");
scheduler.startJob("daily-01", "report", once);
```

Worker 须登记 `@Easy4jTaskHandler("report.refresh")` 并通过 `task.getShardInfo()` 限定数据范围。手动触发时 `task.getParameters()` 包含日期 `2026-12-16` 和地区 `east`，下次定时触发仍使用默认日期。控制台填写 `{"date":"2026-12-16"}` 可达到相同效果。

- 同名参数按顶层键覆盖，嵌套对象整体替换。原类或方法读取 `context.getMergedJobDataMap()`。本机和远程处理器收到过滤内部路由键后的 JSON 快照，顶层 Map 只读。使用可序列化的业务值，避免依赖跨进程后的 Java 类型。JDBC JobStore 还要求参数可按 Quartz 规则持久化。
- `scheduleJob` 按键注册或替换周期任务，`scheduleTempJob` 使用独立键立即执行一次。动态定义在 `handler` 和 `jobClass` 中二选一，直接注册原生 Quartz 类时不支持多片。关闭分发时中心须提供同名处理器。
- `scheduler.updateShardCount(jobKey, 8, 4)` 将 4 片更新为 8 片。任务已删除、原值已变化或定义不可编辑时返回 `false`。可编辑的任务需由 Easy4j 路由、允许永久保留且不在执行结束后回写任务数据。集群多中心避免同时修改同一任务。
- 调度操作还包括 `startJob`、`pauseJob`、`resumeJob` 和 `deleteJob`。完整入口见[调度 API](../src/main/resources/readme.md)。共享业务参数会进入历史详情，勿传令牌、密钥或其他敏感数据。

## 注解任务拆分并传参

如果每份工作共用一个任务键和调度时间，优先用分片。若需要为每份报表传入独立的地区和日期，参考 [DailyReports](../src/test/java/example/schedule/DailyReports.java)。

1. 中心用 `dispatch=false` 的父方法接收调度。手工验证时触发 `report-batch.DailyReports_splitDaily`，参数填 `{"date":"2026-12-15"}`。
2. 分别为 `east` 和 `west` 创建新的 `JobDataMap`，显式写入父批次、日期和地区，调用 `scheduleTempJob` 生成两个 `report-region` 组的任务。子任务只接收各自的参数。
3. Worker 上的 [ReportHandler](../src/test/java/example/schedule/ReportHandler.java) 按 `report.generate` 处理，各有独立流水。父任务成功只表明已提交完毕。若中途提交失败，先前提交的任务仍会执行，重跑应按业务键去重。

## 启动读表并按行分发

[完整报表示例](../src/test/java/example/schedule/)让一个中心独占 `report-plan` 分组。两端启用 `@EnableEasy4jSchedule(basePackages = "example.schedule")`、`@OrmMapperScan(basePackageClasses = ReportPlanMapper.class)` 和 Spring 事务，扫描示例组件并共享业务库。即使使用 Nacos，Worker 仍需连接该业务库。

| 业务计划 | 中心启动时 | Worker 执行时 |
| --- | --- | --- |
| ONCE 且 `completed_execution` 为空 | 以 `plan_id` 为任务名，提交一次性任务 | 按主键、ONCE 和未完成条件更新标记，仅更新一行时生成报表 |
| ONCE 已完成 | 跳过并移除遗留计划 | 重复请求不会再次写入报表 |
| CRON 且表达式有效 | 按键注册或替换周期计划 | 按当次流水生成报表，保留下一个周期 |

[ReportPlanLoader](../src/test/java/example/schedule/ReportPlanLoader.java) 在 Quartz 启动前按主键升序每页读取 200 行。切换触发器类型时移除旧定义，读完全部页面后才清理撤销、完成或失效的计划。单行配置错误写入日志，存储故障会中止启动。运行中新增的计划在下次启动加载，需即时提交时可在业务事务成功后调用同一调度 API。

[ReportHandler.generate](../src/test/java/example/schedule/ReportHandler.java) 使用 `@Transactional(rollbackFor = Exception.class)` 将完成标记和业务结果同库提交。失败时一起回滚，修复后重启中心会重新加载未完成行。外部接口或消息仍需按稳定业务键去重。不要复用已成功的主键，也不要用异步历史代替业务完成标记。

### 运行报表示例

在仓库根目录运行 [ReportScheduleExampleTest](../src/test/java/example/schedule/ReportScheduleExampleTest.java)。示例使用 `DynamicDDL` 创建计划表和结果表，在独立的中心、Worker 容器之间通过回环 TCP 通信，覆盖按地区拆分、节点晚上线、非法日期回滚和重启补发。

```shell
mvn -pl :ej-schedule -am test "-Dtest=ReportScheduleExampleTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
