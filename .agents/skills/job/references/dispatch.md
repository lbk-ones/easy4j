# 任务分发与 Handler

## 分发与执行历史

中心和 Worker 都加 `@EnableEasy4jSchedule`。下表的键以 `easy4j.schedule.` 开头，只对可信内网开放端点和注册库。

| 配置 | 用法 |
| --- | --- |
| `role` | 默认 `CENTER`，共享数据源时 Worker 只改为 `WORKER`。无库中心用内存调度，无持久历史 |
| `port`、`host` | 默认 19010，同机一端改 19011，0 自动分配。多网卡或容器填对端可达地址，核对启动日志 |
| `node-id` | 默认主机地址和端口，保留停发策略需稳定 ID |
| `register-type` | 默认 `JDBC`。切换时两端设 `NACOS` 并引入 `com.alibaba.nacos:nacos-client`，Worker 可无库 |
| `registry-nacos.*` | 优先用专用连接、凭据、命名空间和分组，其次复用服务发现、公共、配置中心连接。换地址另配凭据。业务命名空间默认 `easy4j-schedule`，无启动分组时用 `EASY4J_SCHEDULE` |

[节点注册](../../../../ej-modules/ej-schedule/README.md#切换-worker-注册中心)由 `RegistryFactory.createNodeRegistry` 创建 `Registry`，仅负责发现和停发，独立于 `easy4j.rpc.register-type`。

1. 在 `@Easy4jSchedule` 设 `dispatch=true, handler="report.refresh"`，或用 `JobInfo.setHandler(...).setDispatch(true)` 调 `Easy4jScheduler.scheduleTempJob` 或 `scheduleJob`。仅正数 `fixedRate` 可配首次延时 `delay`（毫秒），后续间隔不变，不能代替一次性任务。
2. 用 `@Easy4jTaskHandler("report.refresh")` 标记无参方法、仅接收 `io.github.lbkones.schedule.handler.TaskContext` 的方法或 `TaskHandler` 实现类。名称在节点内唯一。
3. 配置中心用 `<group>.<实际任务名>.dispatch` 和 `.handler` 覆盖，删除恢复注解。关闭分发执行原任务。无可用节点时中心告警，先找本机同名 Handler，再回退原任务。**停发所有节点仍可回退，停业务请暂停任务。** 同键串行等待回传或超时，超时后远端可能仍在执行。

业务线程用 `io.github.lbkones.schedule.history.JobLog.log("已完成")` 记录日志。中心经 `ej-db-access` ORM 异步写 `sys_his_job_detail`，拥塞或连接超时可能丢记录。`easy4j.schedule.retention-days` 默认 30，非正数不清理。关闭自动建表会停用内置历史和 JDBC 注册。

控制台可查全局执行、历史参数和日志、节点压力及任务计数，按节点停发或恢复，清理过期明细。

## 给 Handler 传参

注入 `Easy4jScheduler`，用 `JobInfo.setJobDataMap(...)` 设默认值。以下仅覆盖 `report.daily-01` 本次的 `date`，其余顶层键和下次触发不变。

```java
import org.quartz.JobDataMap;

JobDataMap once = new JobDataMap();
once.put("date", "2026-12-16");
scheduler.startJob("daily-01", "report", once);
```

中心和远程 Handler 用 `task.getParameters().get("date")` 读取 JSON 快照。框架过滤路由键，顶层 Map 只读。值须可转 JSON，JDBC JobStore 还要求 Quartz 可序列化。参数进入历史，勿传凭据。
