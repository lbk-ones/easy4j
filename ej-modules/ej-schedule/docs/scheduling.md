# 调度任务开发

[快速接入](../README.md#接入) · [控制台分片](../README.md#分片执行与控制台管理) · [分片算法](shard-algorithms.md) · [节点部署与运行策略](operations.md)

## 声明调度与处理器

`@EnableEasy4jSchedule` 扫描所在包及子包，跨包指定 `basePackages`。中心登记任务和处理器，Worker 只登记处理器。Spring 管理的处理器须支持并发调用。

| 入口 | 约定 |
| --- | --- |
| 类任务 | 实现 `org.quartz.Job` 或继承 `AbstractEasy4jJob`。`@Easy4jSchedule` 未填 `name` 时使用类简单名 |
| 方法任务 | 必填 `name`，接收一个 `JobExecutionContext`。实际任务名依次拼接类简单名、下划线、方法名和注解名 |
| 具名处理器 | `@Easy4jTaskHandler` 标在实现 `TaskHandler` 的类或接收一个 `TaskContext` 的方法上。非分片任务还可使用无参方法 |
| 任务键 | `JobKey` 由实际任务名和分组决定，默认分组为 `DEFAULT`。接入前先核对已有定义，避免意外替换任务 |

处理器名区分大小写，长 1 至 256 字符，节点内唯一。开启 `dispatch` 未填 `handler` 时按实际任务名查找。Worker 仅调用已登记处理器，抛异常即失败。

### 时间规则

- `fixedRate` 为正整数毫秒。`delay` 默认 -1，非负值只延迟首次固定触发。手动触发立即执行。启动刷新重算首次时间并保留暂停状态。
- Quartz Cron 含秒，默认 `Asia/Shanghai`，优先于固定间隔。设置初始化延时后不可用 Cron，控制台和配置中心也不能切换。
- `restartRefresh=true` 重启按注解同步，设为 `false` 沿用 JDBC 计划。进程退出清空内存任务。

### 热更新

注解任务订阅 `<分组>.<实际任务名>.dispatch`、`.handler` 和 `.cron`。以[接入示例](../README.md#接入)中的方法为例，配置中心可写入以下键。

```properties
order.OrderTasks_rundaily.dispatch=true
order.OrderTasks_rundaily.handler=order.scan
```

删除分发或处理器覆盖后恢复注解声明，已经开始的批次继续使用原路由。示例设置了 `delay`，要切换为 Cron 请先在代码中移除延时。动态定义直接从 Quartz 读取，更新时由业务重新注册。

## 动态创建任务和分发参数

中心注入 `io.github.lbkones.schedule.Easy4jScheduler`（下称 `scheduler`）。用同包 `JobInfo` 和 `org.quartz.JobDataMap` 注册，处理 `SchedulerException` 及 `UnrecognizedTimeZoneException`。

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

Worker 注册 `@Easy4jTaskHandler("report.refresh")`，按 `task.getShardInfo()` 过滤数据。手动触发等同在控制台填 `{"date":"2026-12-16"}`，保留 `east`，下次定时触发恢复默认日期。

- 参数按顶层键覆盖，嵌套对象整体替换。原任务读 `context.getMergedJobDataMap()`。处理器读 `task.getParameters()`，即剔除路由键的 JSON 快照，顶层只读。参数须能序列化，JDBC 下还须满足 Quartz 持久化要求。历史会记录参数，勿传密钥。
- 周期注册与临时执行见[调度 API](../src/main/resources/readme.md)。动态任务在 `handler` 和 `jobClass` 中二选一，原生 Quartz 类不支持多片。
- `scheduler.updateShardCount(jobKey, 8, 4)` 将 4 片改成 8 片。任务已删、原值变化或不可编辑时返回 `false`。仅限 Easy4j 路由、可永久保留且结束后不回写数据的任务。多中心避免并发修改。

## 注解任务拆分并传参

如果每份工作共用一个任务键和调度时间，优先用分片。若需要为每份报表传入独立的地区和日期，参考 [DailyReports](../src/test/java/io/github/lbkones/schedule/example/schedule/DailyReports.java)。

1. 中心用 `dispatch=false` 的父方法接收调度。手工验证时触发 `report-batch.DailyReports_splitDaily`，参数填 `{"date":"2026-12-15"}`。
2. 分别为 `east` 和 `west` 创建新的 `JobDataMap`，显式写入父批次、日期和地区，调用 `scheduleTempJob` 生成两个 `report-region` 组的任务。子任务只接收各自的参数。
3. Worker 上的 [ReportHandler](../src/test/java/io/github/lbkones/schedule/example/schedule/ReportHandler.java) 按 `report.generate` 处理，各有独立流水。父任务成功只表明已提交完毕。若中途提交失败，先前提交的任务仍会执行，重跑应按业务键去重。

## 启动读表并按行分发

[完整报表示例](../src/test/java/io/github/lbkones/schedule/example/schedule/)让一个中心独占 `report-plan` 分组。两端启用 `@EnableEasy4jSchedule(basePackages = "io.github.lbkones.schedule.example.schedule")`、`@OrmMapperScan(basePackageClasses = ReportPlanMapper.class)` 和 Spring 事务，扫描示例组件并共享业务库。即使使用 Nacos，Worker 仍需连接该业务库。

| 业务计划 | 中心启动时 | Worker 执行时 |
| --- | --- | --- |
| ONCE 且 `completed_execution` 为空 | 以 `plan_id` 为任务名，提交一次性任务 | 按主键、ONCE 和未完成条件更新标记，仅更新一行时生成报表 |
| ONCE 已完成 | 跳过并移除遗留计划 | 重复请求不会再次写入报表 |
| CRON 且表达式有效 | 按键注册或替换周期计划 | 按当次流水生成报表，保留下一个周期 |

[ReportPlanLoader](../src/test/java/io/github/lbkones/schedule/example/schedule/ReportPlanLoader.java) 在 Quartz 启动前按主键升序每页读 200 行。切换触发器先删旧定义，读完才清理失效计划。单行错误记日志，存储故障中止启动。新增计划下次启动加载，需立即生效时在事务提交后注册。

[ReportHandler.generate](../src/test/java/io/github/lbkones/schedule/example/schedule/ReportHandler.java) 用 `@Transactional(rollbackFor = Exception.class)` 同库提交结果和完成标记。失败回滚，修复后重启补发。外部调用和消息按业务键去重，勿复用成功主键或用异步历史判断完成。

### 运行报表示例

在仓库根目录运行 [ReportScheduleExampleTest](../src/test/java/io/github/lbkones/schedule/example/schedule/ReportScheduleExampleTest.java)。示例使用 `DynamicDDL` 创建计划表和结果表，在独立的中心、Worker 容器之间通过回环 TCP 通信，覆盖按地区拆分、节点晚上线、非法日期回滚和重启补发。

```shell
mvn -pl :ej-schedule -am test "-Dtest=ReportScheduleExampleTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
