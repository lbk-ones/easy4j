# 动态任务与控制台

## 在中心动态拆分和加载任务

[调度架构](../../../../ej-modules/ej-schedule/README.md#调度架构)中，仅中心注入 `Easy4jScheduler`。

1. [父任务](../../../../ej-modules/ej-schedule/src/test/java/io/github/lbkones/schedule/example/schedule/DailyReports.java)设 `@Easy4jSchedule(dispatch = false, ...)`，从 `context.getMergedJobDataMap()` 取本次参数。每个子任务用独立 `JobDataMap` 传批次、主键。父任务完成仅代表提交结束，子任务各记流水。
2. [启动加载器](../../../../ej-modules/ej-schedule/src/test/java/io/github/lbkones/schedule/example/schedule/ReportPlanLoader.java)在调度器启动前按稳定主键分页读表，每行一键。未完成 ONCE 调 `scheduleTempJob(job)`，CRON 调 `scheduleJob(job.setCronTab(expression))`。独占分组按键刷新，完整读取成功后再清旧键。
3. [Worker](../../../../ej-modules/ej-schedule/src/test/java/io/github/lbkones/schedule/example/schedule/ReportHandler.java)按主键、ONCE、完成标记为空更新，仅命中一行才执行业务。标记与结果同库同事务，失败回滚。重启只补新增和未完成的 ONCE，外部副作用按业务键去重。异步明细会清理，不能据此判定成功。

`workerOnly` 默认 `false`，允许中心回退。仅在远端执行时用

```java
new JobInfo().setJobGroup(group).setJobName(name).setHandler(handler)
        .setDispatch(true).setWorkerOnly(true).setJobDataMap(params);
```

无节点、停发或明确拒绝时，原始一次性触发器按心跳间隔延期，超过 `easy4j.schedule.timeout-millis` 即拒绝。Cron 和手工触发只拒绝本次。受理不明不重发。

## 从控制台操作

启用 `ej-console` 后进入「任务调度」，查看任务、触发器、后续计划、本节点执行和进程指标。

- 手动传 `{"date":"2026-12-16"}`，原任务读 `context.getMergedJobDataMap()`，Handler 读 `task.getParameters()`。
- 选定触发器改 Cron 立即生效，带初始化延时的固定间隔触发器不可改。重启仍受 `restartRefresh` 和配置中心覆盖影响。
- 取消只中断本节点指定实例。方法须响应线程中断，类任务实现 Quartz `InterruptableJob`，在 `interrupt()` 通知退出。
