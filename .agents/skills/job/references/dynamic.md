# 动态任务与控制台

## 在中心动态拆分和加载任务

- 父方法标注 `@Easy4jSchedule(dispatch = false, ...)`，仅在中心注入 `Easy4jScheduler`。从 `context.getMergedJobDataMap()` 读取本次覆盖，循环中每个子任务创建独立的 `JobDataMap`，显式放入批次、业务主键等参数。父任务完成只表示提交结束，子任务各自有独立流水。
- 仅限远端执行时，动态定义使用 `new JobInfo().setJobGroup(group).setJobName(name).setHandler(handler).setDispatch(true).setWorkerOnly(true).setJobDataMap(params)`。默认 `workerOnly=false` 允许中心回退。限制远端时，节点未上线、停发或明确拒绝会让原始一次性触发器按心跳间隔延后，最长等待 `easy4j.schedule.timeout-millis`，超时拒绝。Cron 和手工触发只拒绝本次，后续周期保留。受理结果不明时不重发。
- 启动读表使用中心专属组件，在调度器启动前按稳定主键分页加载。每行对应一个任务键。未完成 ONCE 使用 `scheduleTempJob(job)`，CRON 使用 `scheduleJob(job.setCronTab(expression))`。独占分组内按键刷新计划，完整读取成功后才清理已失效的旧键。不要用可能被清理的异步执行明细判断业务成功。
- Worker 以主键、ONCE 模式和完成标记为空作为更新条件，只有更新一行才执行业务。标记与业务结果必须同库同事务提交，失败回滚。重启仅补新增和未完成的 ONCE，外部副作用另用业务键去重。

参见[架构图与示例](../../../../ej-modules/ej-schedule/README.md#调度架构)、[注解方法拆分](../../../../ej-modules/ej-schedule/src/test/java/example/schedule/DailyReports.java)、[启动加载器](../../../../ej-modules/ej-schedule/src/test/java/example/schedule/ReportPlanLoader.java)及 [Worker 事务](../../../../ej-modules/ej-schedule/src/test/java/example/schedule/ReportHandler.java)。

## 从控制台操作

应用同时启用 `ej-console` 时，可在控制台进入「任务调度」查看任务、触发器、后续触发计划、当前节点运行中的执行和本进程指标。

- 手动触发可填 `{"date":"2026-12-16"}`。原调度入口通过 `context.getMergedJobDataMap()` 读取，具名 Handler 通过 `task.getParameters()` 读取。
- 修改 Cron 时选中具体触发器。已设置初始化延时的固定间隔触发器不支持改用 Cron。更新立即生效，注解的 `restartRefresh` 和配置中心覆盖仍影响重启时的规则。
- 取消操作向当前节点的指定触发实例发送中断。方法级任务需要响应线程中断，类任务应实现 Quartz `InterruptableJob` 并在 `interrupt()` 中通知自身退出。
