# 任务分发与 Handler

## 分发与执行历史

任务声明使用 `@Easy4jSchedule`。仅正数 `fixedRate` 允许指定 `delay`，单位毫秒，表示启动到首次执行的初始化延时，不改变后续间隔。不能用 `delay` 代替一次性任务。运行时可使用 `JobInfo.setHandler(...).setDispatch(true)` 和 `Easy4jScheduler.scheduleTempJob` 或 `scheduleJob` 按名称注册任务。

- 中心默认 `easy4j.schedule.role=CENTER`，用 `dispatch=true, handler="report.refresh"` 开启分发。订阅 `<group>.<实际任务名>.dispatch` 和 `.handler`，删除覆盖恢复注解。关闭时执行原任务。
- 已有共享数据源时，中心无需调度配置，Worker 只需 `easy4j.schedule.role=WORKER`。无数据源地址的中心默认使用内存调度。两端使用 `@EnableEasy4jSchedule`。默认业务命名空间为 `easy4j-schedule`，未指定启动分组时 Nacos 的调度分组默认为 `EASY4J_SCHEDULE`。中心与 Worker 均默认监听 19010，同机冲突时给其中一端设置 `easy4j.schedule.port=19011`，显式为 0 时自动分配。启动日志提示连接方式。多网卡或容器环境按需配置对端可达的 `easy4j.schedule.host`。节点 ID 默认为主机地址和端口，需要保留停发策略时可指定稳定的 `easy4j.schedule.node-id`。只对可信内网开放调度端点及注册库。
- 两端的 `easy4j.schedule.register-type` 默认 `JDBC`。切换 Nacos 时均设置 `NACOS` 并引入 `com.alibaba.nacos:nacos-client`。连接、凭据、命名空间、分组继承 Easy4j 启动配置，优先服务发现，再用公共连接，仅有配置中心地址时复用该连接。模块专用 `easy4j.schedule.registry-nacos.*` 优先。使用不同地址时另配凭据。详见[配置示例](../../../../ej-modules/ej-schedule/README.md#切换-worker-注册中心)。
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
