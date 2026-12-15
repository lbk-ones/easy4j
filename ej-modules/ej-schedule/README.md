# Easy4j Schedule 调度与任务分发

`ej-schedule` 支持单机运行，也可以让一个中心把任务交给多个 Worker。服务启动后查找日志中的 `[Easy4j Schedule] CENTER` 或 `[Easy4j Schedule] WORKER`，核对实际角色、命名空间、处理器和通信地址。

## 调度架构

![ej-schedule 调度中心、分发中心、注册中心、Worker、执行明细和业务库的关系](docs/architecture.svg)

[放大架构图](docs/architecture.svg) · [注解任务拆分并传参](#注解任务拆分并传参) · [启动读表并按行分发](#启动读表并按行分发) · [运行报表示例](#运行报表示例)

`CENTER` 和 `WORKER` 是两种部署角色。中心内的 Quartz 决定**何时触发**，`RoutingJob` 把触发事件交给 `DispatchCenter`。分发中心决定**在哪里执行**，通过 `ej-registry` 查找具名 Handler，通过 `ej-rpc` 发送参数和接收回传。Worker 的工作池限制同时执行业务的数量。控制台可以停发某个节点，已受理的任务继续执行。

| 调用方式 | 没有可用 Worker 时的行为 |
| --- | --- |
| 注解任务 `dispatch=false` | 中心执行原方法或任务类，适合拆分子任务 |
| 注解任务 `dispatch=true` | 告警，优先执行中心同名 Handler，否则执行原方法或任务类 |
| 动态 Handler 任务 `dispatch=true` | 默认回退中心同名 Handler，没有该 Handler 时失败 |
| 动态任务再加 `workerOnly=true` | 禁止本机回退。一次性任务限时等待，Cron 本次拒绝，后续周期保留 |

`workerOnly` 是 `JobInfo` 的可选属性，默认 `false`。只允许与 `dispatch=true`、非空 `handler`、任务名和分组共同使用。原始一次性触发器在注册中心可用但节点未上线、全部停发、明确拒绝或请求确定未发出时按 `heartbeat-millis` 延后，等待上限为 `timeout-millis`。默认每 5 秒再试，最长 30 分钟。延后通过重排触发器完成，不占用线程睡眠。等待超时、未配置注册中心或手动补跑时无节点均记为 `REJECTED`。明确拒绝的分发尝试可能各有流水。注册中心查询异常和 RPC 受理结果不明时不会自动重复派发。

## 接入

本仓源码为 Easy4j 2.1.7，Java 17，Quartz 2.5.2。应用引入 `io.github.lbk-ones:ej-schedule` 和 `org.quartz-scheduler:quartz`。`ej-schedule` 对 Quartz 声明 `provided`，已有 Easy4j Starter 包含前者时只需补 Quartz 核心运行时。`ej-schedule` 依赖 [ej-rpc](../ej-rpc/readme.md)，由后者传递引入 [ej-registry](../ej-registry/README.md)。调度通信无需额外启用业务 RPC 注解。项目初始化器的「定时任务示例」可生成能直接运行的应用。

在配置类上加 `@EnableEasy4jSchedule`。默认扫描该类所在包及子包，跨包时显式指定 `basePackages`。使用 `@Easy4jSchedule` 定义任务。类任务实现 `org.quartz.Job` 或继承 `AbstractEasy4jJob`。方法任务需要填写 `name`，并接收一个 `JobExecutionContext` 参数。

框架配置前缀为 `easy4j.schedule.*`，Quartz 引擎使用 `spring.quartz.*`。控制台页面使用 `#/schedule`，接口前缀为 `/api/schedule`。默认指标前缀为 `easy4j.schedule.job.exe`。

## 声明调度与处理器

下面的组件可同时部署在中心和 Worker，业务处理器要能安全地被多线程调用。只在 Worker 部署业务时，中心仍需要原调度方法，且要考虑无节点时的本机回退。

```java
import easy4j.infra.schedule.Easy4jSchedule;
import easy4j.infra.schedule.Easy4jTaskHandler;
import easy4j.infra.schedule.handler.TaskContext;
import easy4j.infra.schedule.history.JobLog;
import org.quartz.JobExecutionContext;
import org.springframework.stereotype.Component;

/**
 * 展示同一个业务名称在中心本机和远程节点上的两种执行入口。
 */
@Component
public class ReportTasks {

    /**
     * 服务启动五秒后首次调度，此后每分钟触发。
     *
     * @param context 合并了本次手工触发参数的 Quartz 上下文
     */
    @Easy4jSchedule(name = "daily", group = "report", fixedRate = 60_000, delay = 5_000,
            dispatch = true, handler = "report.refresh")
    public void run(JobExecutionContext context) {
        JobLog.log("中心执行报表 " + context.getMergedJobDataMap().get("date"));
    }

    /**
     * 记录业务日期，可在本次执行详情中查看。
     *
     * @param task 处理器所在节点独享的业务参数快照
     */
    @Easy4jTaskHandler("report.refresh")
    public void refresh(TaskContext task) {
        JobLog.log("处理报表 " + task.getParameters().get("date"));
    }
}
```

- `fixedRate` 为正数毫秒。**`delay` 仅用于固定间隔任务的初始化延时**，未设置为 -1，显式设置为非负毫秒。首次等待后按 `fixedRate` 重复，业务执行期间没有额外延时。单独设置、和 Cron 共用或小于 -1 均报错。启动刷新时重新计算首次时间，保留已暂停状态。手动触发不受初始化延时约束。
- 不指定 `delay` 时，Cron 仍优先于固定间隔，时区默认 `Asia/Shanghai`。显式指定延时的任务不允许通过控制台或热更新转成 Cron。
- `@Easy4jTaskHandler` 可用于无参方法、仅接收 `TaskContext` 的方法，或实现 `easy4j.infra.schedule.handler.TaskHandler` 的类。名称区分大小写，长度 1 到 256 个字符，同一节点不能重复，多节点可注册同名处理器。处理器正常返回表示成功，抛出异常表示失败。
- `TaskContext` 包含 `executionId`、`jobId`、`handler`、`startedAt` 和 `parameters`。参数使用 JSON 对象，排除框架的类名、方法名、日志和指标配置等内部键。查找处理器只使用已登记的业务名称。
- 开启分发时未填写 `handler` 则使用实际任务名。关闭分发的注解任务直接执行原类或方法。没有匹配、在线且允许分发的节点时，中心告警，先执行本机同名处理器，找不到再执行原任务。**普通注解任务在全部节点停发时仍会执行本地回退**。要停止业务，应暂停调度任务。

### 热更新

配置中心键使用 `分组.实际任务名.属性`。类任务使用注解名，省略时使用类简单名。方法任务按已有约定把类简单名、下划线、方法名和注解名拼在一起。上例手动触发使用 `report.ReportTasks_rundaily`，运行时可更改下列两项。

```properties
report.ReportTasks_rundaily.dispatch=true
report.ReportTasks_rundaily.handler=report.refresh
```

后续触发读取更新后的快照，删除覆盖键后恢复声明值。在途任务继续使用原路由。Cron 热更新键为 `<组>.<实际任务名>.cron`。配置订阅由应用当前使用的配置中心提供。

### 动态创建任务和分发参数

在业务服务中注入 `Easy4jScheduler`，按业务定义构造 `JobInfo`。无须为每条定义新建 Java 类。下面在方法体中使用已注入的 `scheduler`。

```java
import easy4j.infra.schedule.JobInfo;
import org.quartz.JobDataMap;

JobDataMap params = new JobDataMap();
params.put("date", "2026-12-15");
params.put("region", "east");
JobInfo definition = new JobInfo()
        .setJobName("daily-01")
        .setJobGroup("report")
        .setHandler("report.refresh")
        .setDispatch(true)
        .setJobDataMap(params)
        .setCronTab("0 0 8 * * ?");
scheduler.scheduleJob(definition);

JobDataMap once = new JobDataMap();
once.put("date", "2026-12-16");
scheduler.startJob("daily-01", "report", once);
```

`scheduleJob` 按键注册或替换周期任务。立即执行一次可用 `scheduleTempJob`，传入独立的任务键即可。动态定义选择 `handler` 或 `jobClass` 之一，原执行类路径保持兼容。按处理器名建立的动态任务直接读取本次持久定义，修改时重新调用调度 API，无需为大量临时键创建配置订阅。关闭分发时必须在中心提供同名处理器。可通过 `startJob`、`pauseJob`、`resumeJob`、`deleteJob` 管理已有任务。

#### Handler 会收到哪些参数

上面的 `startJob` 立即触发一次。`refresh(TaskContext task)` 通过 `task.getParameters().get("date")` 得到 `2026-12-16`，`get("region")` 仍为 `east`。下一次定时触发继续使用原日期 `2026-12-15`。同样可以在控制台手动触发时填写 `{"date":"2026-12-16"}`。给前面的注解任务传参时，调用 `scheduler.startJob("ReportTasks_rundaily", "report", once)`。

- `JobInfo.setJobDataMap(...)` 设置默认参数。触发时按顶层键合并，同名键由本次参数覆盖，嵌套对象整体替换。控制台和 Java API 遵循同一规则。
- 远程 Handler 与中心回退的同名 Handler 都收到 `TaskContext` 的 JSON 快照，顶层 Map 只读。需要参数时选择带 `TaskContext` 的入口。原始调度方法通过 `JobExecutionContext.getMergedJobDataMap()` 读取。
- 使用字符串、数字、布尔值、数组和对象等 JSON 数据。不要依赖 Java 类型在跨进程后保持不变。分发参数无法序列化时，本次执行在调用 Handler 前失败。使用 JDBC JobStore 时，持久化任务参数还需满足 Quartz 的序列化要求。执行详情会记录合并后的参数，请勿传入密钥和令牌。

### 注解任务拆分并传参

假设每天 8 点要分别生成华东、华西两份报表。父任务运行在中心，注入 `Easy4jScheduler`，每个分区提交一个独立的临时任务。下面摘自 [DailyReports.java](src/test/java/example/schedule/DailyReports.java)，类上使用 `@Component` 和 `@ConditionalOnProperty(name = "easy4j.schedule.role", havingValue = "CENTER", matchIfMissing = true)`，避免 Worker 注入中心的调度 API。

```java
@Easy4jSchedule(name = "Daily", group = "report-batch", cron = "0 0 8 * * ?",
        dispatch = false, allowConcurrent = false)
public void split(JobExecutionContext context) throws SchedulerException {
    String batch = context.getFireInstanceId();
    String date = context.getMergedJobDataMap().getString("date");
    if (StrUtil.isBlank(date)) {
        date = context.getScheduledFireTime().toInstant()
                .atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString();
    }
    for (String region : List.of("east", "west")) {
        var params = new JobDataMap();
        params.put("batchId", batch);
        params.put("date", date);
        params.put("region", region);
        String name = batch + "-" + region;
        scheduler.scheduleTempJob(new JobInfo()
                .setJobGroup("report-region")
                .setJobName(name)
                .setHandler("report.generate")
                .setDispatch(true)
                .setWorkerOnly(true)
                .setJobDataMap(params));
        JobLog.log("已提交分区 " + name);
    }
}
```

在控制台触发 `report-batch.DailyReports_splitDaily` 并传入 `{"date":"2026-12-15"}`，或者在中心调用下面的代码。手工补跑只影响本批次。

```java
var params = new JobDataMap();
params.put("date", "2026-12-15");
scheduler.startJob("DailyReports_splitDaily", "report-batch", params);
```

Worker 上的最小接收方法如下。运行完整示例时使用 [ReportHandler.java](src/test/java/example/schedule/ReportHandler.java)，同一节点只注册一份 `report.generate`。

```java
@Easy4jTaskHandler("report.generate")
public void generate(TaskContext task) {
    var data = task.getParameters();
    JobLog.log("批次 " + data.get("batchId") + " 处理 " + data.get("region") + " " + data.get("date"));
}
```

两份子任务的 `batchId`、`date` 相同，`region` 分别为 `east` 和 `west`，各有独立的 `executionId` 和执行日志。子任务只收到显式放入新 `JobDataMap` 的参数。父任务成功表示提交结束，子任务结果需按批次查看各自的历史。如果中途提交失败，已提交的子任务仍会执行。重复补跑会创建新批次，业务需要去重时应另设业务唯一键。

### 启动读表并按行分发

[完整示例源码](src/test/java/example/schedule/)演示一个中心和多个 Worker 共用报表业务库。每条有效的未完成计划对应一个独立的 Quartz 任务，组为 `report-plan`，任务名为稳定的 `plan_id`。本例只在中心启动时读表，运行期间新增的计划在下次启动时加载。需要即时生效时，可在保存计划的业务事务提交后调用相同的调度 API。

| plan_id | run_mode | region | business_date | cron_expression | completed_execution | 本次启动 |
| --- | --- | --- | --- | --- | --- | --- |
| 101 | ONCE | east | 2026-12-15 | 空 | 空 | 立即提交给 Worker |
| 102 | ONCE | west | 2026-12-14 | 空 | 已成功的执行流水 | 跳过 |
| 103 | CRON | north | 空 | `0 0 8 * * ?` | 空 | 每天上海时间 8 点触发，按当次日期生成 |

**接入业务表**

1. 两端启用 `@EnableEasy4jSchedule(basePackages = "example.schedule")`、`@OrmMapperScan(basePackageClasses = ReportPlanMapper.class)` 和 Spring 事务管理，确保应用扫描到示例组件。仅 Worker 配置 `easy4j.schedule.role=WORKER`。两端使用相同的注册中心与命名空间。若在同一主机运行，给其中一端设置不同端口。
2. 用 [ReportPlan](src/test/java/example/schedule/ReportPlan.java) 映射计划表 `demo_report_plan`，用 [ReportOutput](src/test/java/example/schedule/ReportOutput.java) 映射结果表 `demo_report_output`。启动加载前准备好表和初始数据。测试的 `createSchema()` 演示如何使用 `DynamicDDL` 建表。可替换成自己的实体和业务表。
3. [ReportPlanMapper](src/test/java/example/schedule/ReportPlanMapper.java) 和 [ReportOutputMapper](src/test/java/example/schedule/ReportOutputMapper.java) 使用 `ej-db-access`。Worker 必须能访问同一业务库，两次写入使用同一事务管理器并参与 Spring 事务。即使注册中心使用 Nacos，这个示例也需要业务库。

**中心加载**

[ReportPlanLoader](src/test/java/example/schedule/ReportPlanLoader.java) 只在中心创建。它在 `@PostConstruct` 中、Quartz 启动前按主键升序每页读取 200 行，跳过已有成功流水的行。每行构建独立定义，核心逻辑如下。

```java
var data = new JobDataMap();
data.put("planId", row.getPlanId().toString());
data.put("runMode", row.getRunMode());
data.put("region", row.getRegion());
if (StrUtil.isNotBlank(row.getBusinessDate())) {
    data.put("date", row.getBusinessDate());
}

var job = new JobInfo()
        .setJobGroup("report-plan")
        .setJobName(row.getPlanId().toString())
        .setHandler("report.generate")
        .setDispatch(true)
        .setWorkerOnly(true)
        .setJobDataMap(data);

if (ReportPlan.ONCE.equals(row.getRunMode())) {
    scheduler.scheduleTempJob(job);
} else if (ReportPlan.CRON.equals(row.getRunMode())
        && scheduler.isValidCronExpression(row.getCronExpression())) {
    scheduler.scheduleJob(job.setCronTab(row.getCronExpression()));
}
```

本例按**一个中心独占 `report-plan` 分组**设计。完整加载器会刷新待执行 ONCE 的参数和等待期限，同键覆盖周期计划，切换触发器类型时先移除旧定义。读完所有页后删除本组中被撤销、已完成或配置无效的旧任务。单行配置错误记入日志，存储故障会中止启动。不要在该分组放置其他来源的任务，也不要复用已完成的主键。大量行会创建等量的任务定义，并发执行量由中心和 Worker 的容量共同限制。

**Worker 保证已成功的 ONCE 不再执行业务**

```mermaid
sequenceDiagram
    participant C as 中心加载器
    participant D as 业务库
    participant Q as Quartz 与分发中心
    participant W as Worker
    C->>D: 按主键分页查询未完成行
    D-->>C: ONCE 和 CRON 计划
    C->>Q: 每行一个 JobKey 和独立参数
    Q->>W: 按 Handler 名派发，携带 executionId
    alt ONCE
        W->>D: 开启事务，条件更新成功流水
        alt 更新 1 行
            W->>D: 写入报表并提交，异常则整体回滚
        else 已完成或已撤销
            W-->>W: 跳过业务写入
        end
    else CRON
        W->>D: 按本次流水生成报表，保留下个周期
    end
    W-->>Q: 异步回传执行结果和 JobLog
```

[ReportHandler.generate](src/test/java/example/schedule/ReportHandler.java) 使用 `@Transactional(rollbackFor = Exception.class)`。它先按主键、`run_mode=ONCE`、`completed_execution IS NULL` 做条件更新，只有更新到一行的调用才生成报表。标记和结果在同一个事务中生效。

- 提交成功后，即使回传丢失、明细被清理或中心重启，也不会再次装载已完成的 ONCE。CRON 始终保留空标记。
- 业务异常使结果与标记一起回滚。修复数据后重启中心，未完成行和新增行会重新提交。Worker 已受理后的业务失败不会在本轮启动中无限重试。
- 这项保证覆盖同库事务内的写入。调用外部接口、发送消息等副作用时，仍应使用 `plan_id` 等稳定业务键实现幂等。控制台补跑仅覆盖业务参数，勿修改 `planId`、`runMode` 等身份字段。

### 运行报表示例

在仓库根目录用 Java 17 运行 [ReportScheduleExampleTest](src/test/java/example/schedule/ReportScheduleExampleTest.java)。测试启动独立的中心和 Worker Spring Boot 容器，使用 H2 和真实回环 TCP 连接，无需准备外部服务。

```shell
mvn -pl :ej-schedule -am test "-Dtest=ReportScheduleExampleTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

用例覆盖父任务拆分、传参和日志回传，内存及 JDBC 两种调度存储下的 Worker 晚上线、失败回滚、重启跳过成功行与补发新增行，以及 JDBC 中待执行计划改为 Cron、撤销和参数修改。测试故意传入一次非法日期以验证事务回滚，最终以测试断言为准。

## 节点部署

默认角色是 `CENTER`。添加 `@EnableEasy4jSchedule` 后，单机启动无需填写调度参数。配置了主库地址时默认使用 JDBC 和原有 Quartz 集群设置。没有主库地址时自动使用内存调度，进程退出后调度状态不保留。没有数据源时不记录持久化历史，也不能使用 JDBC 注册。显式指定 JDBC 但连接失败时会报告错误。

**共享数据库的两台主机**

中心无需额外配置。工作节点使用同一注册库，并在应用配置文件中增加一行。

```properties
easy4j.schedule.role=WORKER
```

中心在启用分发后监听回传，Worker 启动时监听受理请求。两端默认端口均为 `19010`。同机部署端口冲突时，在其中一个进程设置 `easy4j.schedule.port=19011`，也可以显式填 `0` 申请空闲端口。Worker 地址由注册中心发布，回传地址随任务发送。双方不需要手工填写对端端口。

启动日志中的 `[Easy4j Schedule]` 显示实际监听地址和对端配置。监听地址沿用 `easy4j.rpc.server.bind-address`。多网卡和容器环境可使用 `easy4j.schedule.host` 指定对端可达的公布地址，确保两端端口双向可达。需要跨重启保留停发策略时，指定稳定、唯一的 `easy4j.schedule.node-id`。多台机器需要时钟同步，只对可信内网开放端点和注册库。应用另行启用业务 RPC 时，默认使用独立端口 `9898`，详见 [RPC 文档](../ej-rpc/readme.md)。

### 切换 Worker 注册中心

中心与 Worker 启动时都通过 [RegistryFactory.createNodeRegistry](../ej-registry/README.md#按业务名管理节点) 创建客户端。`easy4j.schedule.register-type` 默认 `JDBC`，复用应用数据源中的 `sys_e4j_jdbc_reg_data`。这个开关独立于 `easy4j.rpc.register-type`。如需自定义实现，可提供名为 `scheduleRegistry` 的 `Registry` Bean。

使用 Nacos 时双方引入 `com.alibaba.nacos:nacos-client`（本仓使用 3.2.2）。如果应用启动已经配置 Easy4j Nacos，双方只需增加以下配置并重启。

```properties
easy4j.schedule.register-type=NACOS
```

- 启动连接优先使用 `easy4j.nacos-discovery-url`，其次为 `easy4j.nacos-url`，仅配置了 `easy4j.nacos-config-url` 时复用配置中心连接。命名空间、分组和认证信息随启动配置带入。地址支持 `host:8848@用户名:密码` 简写。
- `easy4j.schedule.registry-nacos.*` 的显式项优先。切换到不同的专用地址时要单独提供该地址的凭据。Nacos 命名空间 ID 使用 `registry-nacos.namespace`，与业务域 `easy4j.schedule.namespace` 是两个维度。两端保持这两项和分组一致。
- 同时启用业务 RPC 时可用 `easy4j.rpc.register-type=NACOS` 复用同一套启动连接，业务 RPC 的专用配置不覆盖调度端设置。

每个 Worker 发布一个临时实例，元数据包含全部 Handler 名和负载，中心按名称建立索引。停发策略保存在 `<group>_POLICY` 分组，须为中心授予对应读写权限。

Nacos 模式的 Worker 可不配置数据源。中心的 Quartz JobStore 与执行历史独立选择存储。无数据源的中心默认使用 `spring.quartz.job-store-type=memory`，此时不保存历史。

停机时先停接收和心跳，注销本会话，等待执行池收尾，再排空明细队列并关闭传输。内置注册中心及 RPC 均登记 JVM 停机钩子，进程异常消失由租约过期剔除。

| `easy4j.schedule` 下的属性 | 默认值 | 含义 |
| --- | --- | --- |
| `register-type` | `JDBC` | Worker 发现后端，支持 `JDBC` 和 `NACOS`，启动时生效 |
| `registry-nacos.group` | `EASY4J_SCHEDULE` | 未指定启动分组时使用默认调度组，两端一致 |
| `registry-nacos.check-period` / `connect-timeout` | 5000 / 10000 | Naming 连接检查周期和启动连接超时，单位毫秒 |
| `role` | `CENTER` | 中心调度或 `WORKER` 执行 |
| `namespace` | `easy4j-schedule` | 注册发现、历史、统计和清理边界，同库的独立应用请设不同值 |
| `node-id` | 空 | Worker 默认按地址和端口生成，建议设置稳定且唯一的编号 |
| `host` / `port` | 本机地址 / 19010 | 中心和 Worker 共用默认值，显式设为 0 时自动分配 |
| `print-log` | true | 允许打印任务起止日志，单个任务可禁用 |
| `restart-check-delete` | true | 启动时清理已移除的注解任务触发器 |
| `heartbeat-millis` | 5000 | 心跳毫秒数，租期为三个周期，发现结果缓存最长一秒 |
| `worker-threads` | 32 | 工作池最大并发，满载明确拒绝，不在通信线程执行业务 |
| `rpc-timeout-millis` | 3000 | 单次受理或回传 RPC 超时 |
| `timeout-millis` | 1800000 | 从分发开始的回传等待和历史超时判定时限，也用作仅限 Worker 的一次性任务首次等待上限 |
| `max-pending` | 65536 | 每个中心同时等待回传的流水上限 |
| `queue-capacity` | 8192 | 每端明细队列允许积压的事件数 |
| `retention-days` | 30 | 结束后保留的天数，非正值关闭自动及手动清理 |

`easy4j.disabled.db.autoddl=true` 时默认 JDBC 调度、内置 JDBC 注册和执行历史均停用。内存调度仍可执行本机任务。Worker 必须有可用的注册中心和至少一个处理器，否则启动报错。

## 并发、失败和执行记录

中心按业务名查找候选节点，用心跳中的执行数与中心尚未收到回传的数量估算压力，优先选择负载比例低的节点，同等压力轮转。只有明确未发出或对端拒绝时才尝试其他节点。全部拒绝或等待表已满时记录 `REJECTED`。注册库查询故障记录失败，不会误判为没有节点。受理结果不明时不重发，等待原节点回传或超时。业务若涉及外部副作用，请按业务单号实现幂等。

`allowConcurrent=true` 时，中心收到受理响应即可释放 Quartz 工作线程。设为 `false` 或原类标记 `@DisallowConcurrentExecution` 时，同一 JobKey 在 Quartz 约束下等待回传或超时，中心工作线程也会被占用。独立中心的默认 Quartz 工作池为 25 个平台线程，可通过 `spring.quartz.properties.org.quartz.threadPool.threadCount` 配置。超时只结束等待和记录状态，不强制终止远端业务。

`sys_his_job_detail` 由中心通过 `ej-db-access` 动态建表。批量写入、条件更新、分页查询、统计和过期清理均使用该模块的 ORM，分页语法由数据源方言生成。按命名空间和流水号关联开始、接收、结束事件，保留任务定义 ID、Handler、节点、分发参数、时间戳、执行耗时和日志。状态有 `RUNNING`、`SUCCESS`、`FAILED`、`REJECTED`、`TIMEOUT`。执行时长取执行端的单调时钟，单位毫秒。第一条终态生效，乱序到达的开始消息不会把状态改回运行中。

写入、更新和 Worker 回传均使用有界无锁队列。中心按批次写库，Worker 在后台回传接收和结束快照。队列满、进程退出或后台故障可能丢失明细，不影响业务执行结果。后台按 1 到 60 秒间隔检查未结束记录。参数和日志最多保留 32768 和 16384 个 UTF-16 代码单元。`JobLog.log(...)` 绑定当前任务线程，不自动传递到业务另起的线程。请避免将凭据写入参数和日志。

在[控制台](../ej-console/README.md)的「任务调度」查看执行历史、仪表盘及工作节点。首次清理在启动约一分钟后执行，之后每小时按结束时间分批删除过期记录。手动清理同样遵循保留期，范围为当前命名空间，保留运行中的记录。停发仅阻止新任务，已受理任务继续执行，重启复用原节点编号会保留停发策略。

## 验证

仓库根目录使用 Java 17 执行以下命令。测试使用独立 Spring 容器、H2 和回环网络端口，覆盖本地调度、跨端执行、热切换、并发派发、超时维护和控制台治理。

```shell
mvn -pl :ej-schedule -am test "-Dtest=*Schedule*Test,Dispatch*Test,JobHistoryTest,JdbcNodeRegistryTest,NacosNodeRegistryTest,RegistryShutdownTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

### 真实注册中心与数据库联调

使用专用空库和独立的 Nacos 测试实例。用例会创建注册表、Quartz 调度表和历史表，保留执行明细供复核。不要指向业务库。测试类路径已包含 JDBC 驱动及测试范围的 Nacos 客户端。

| 环境变量 | 用途 |
| --- | --- |
| `EASY4J_TEST_MYSQL_URL`、`EASY4J_TEST_MYSQL_USER`、`EASY4J_TEST_MYSQL_PASSWORD` | MySQL 的 JDBC 地址和账号 |
| `EASY4J_TEST_POSTGRES_URL`、`EASY4J_TEST_POSTGRES_USER`、`EASY4J_TEST_POSTGRES_PASSWORD` | PostgreSQL 的 JDBC 地址和账号 |
| `EASY4J_TEST_NACOS` | Naming 地址，如 `127.0.0.1:8848`。Docker 映射时同时开放客户端 gRPC 端口，宿主机端口与 Naming 端口相差 1000 |

```shell
mvn -pl :ej-schedule -am test "-Dtest=JdbcDatabaseRegistryTest,NacosRegistryTest,NacosRpcIntegrationTest,DispatchBackendTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

`DispatchBackendTest` 对每个已配置的数据库分别使用 JDBC 和 Nacos 注册。一个 JVM 内启动独立的中心与 Worker 容器，通过回环地址上的真实 RPC 端口通信。中心使用非集群 JDBC JobStore，JDBC Worker 使用独立连接池，Nacos Worker 无数据源。每组依次检查单次参数覆盖、停发跨心跳生效、中心本地回退、恢复后远程执行、日志与参数回写，以及退出后注销。缺少对应环境变量时跳过该组合，完整联调应看到四组全部通过。
