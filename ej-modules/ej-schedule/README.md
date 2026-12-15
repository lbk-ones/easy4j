# Easy4j Schedule 调度与任务分发

单机应用可以直接运行定时任务。工作量增大时，把同一批数据按编号划分，让多个 Worker 并行处理。可在[运维控制台](../ej-console/README.md)调整分片数、观察进度、停止派发和补跑单片。

## 调度架构
![Quartz 触发任务，中心按分片派发，Worker 执行并回传结果](docs/architecture.svg)

[放大架构图](docs/architecture.svg) · [分片算法](docs/shard-algorithms.md) · [S3 任意键分片与断点续扫](docs/s3-scan.md) · [任务开发](docs/scheduling.md) · [部署与运维](docs/operations.md)

## 接入

本仓使用 Easy4j 2.1.7、Java 17 和 Quartz 2.5.2。应用需要 `io.github.lbk-ones:ej-schedule` 和 `org.quartz-scheduler:quartz`。前者已由 Starter 引入时，只需补充 Quartz 核心依赖。也可用[项目初始化器](../ej-initializr/README.md#在控制台验证任务分片)生成定时任务示例。

在配置类上添加 `@EnableEasy4jSchedule`（包名 `easy4j.infra.schedule`），把以下组件放在同包或子包中。默认角色为 `CENTER`，无主库地址时使用内存调度。首次触发等待 5 秒，之后每分钟执行一批。

```java
import easy4j.infra.schedule.Easy4jSchedule;
import easy4j.infra.schedule.Easy4jTaskHandler;
import easy4j.infra.schedule.ShardInfo;
import easy4j.infra.schedule.handler.TaskContext;
import easy4j.infra.schedule.history.JobLog;
import org.quartz.JobExecutionContext;
import org.springframework.stereotype.Component;

/**
 * 按订单编号划分查询范围，中心和 Worker 共用同一套规则。
 */
@Component
public class OrderTasks {
    /**
     * 在中心按计划触发，同一任务的下一批等待本批结束。
     *
     * @param context 本次触发的 Quartz 上下文
     */
    @Easy4jSchedule(name = "daily", group = "order", fixedRate = 60_000, delay = 5_000,
            handler = "order.scan", shardCount = 4, allowConcurrent = false)
    public void run(JobExecutionContext context) {
        scan(ShardInfo.current(context));
    }

    /**
     * 开启分发后供 Worker 或中心本机回退调用。
     *
     * @param task 当前分片的任务快照
     */
    @Easy4jTaskHandler("order.scan")
    public void handle(TaskContext task) {
        scan(task.getShardInfo());
    }

    /**
     * 演示当前分片的查询边界，实际查询应包含下界并排除上界。
     *
     * @param shard 本片编号和总数
     */
    private void scan(ShardInfo shard) {
        var range = shard.range(100, 200);
        JobLog.log("订单范围 [" + range.startInclusive() + ", " + range.endExclusive() + ")");
    }
}
```

## 分片执行与控制台管理

**先让业务按片查询，再增加分片数。** 框架对每一片调用一次业务入口。上例在本机依次执行 4 片，编号从 0 开始，第一片负责 `[100, 125)`。分片数与节点数相互独立，默认 1，最大 16,777,216。

1. 在中心启用 `ej-console`，打开「任务调度 → 任务定义」，找到 `order.OrderTasks_rundaily`。点击分片数，改为 2 后「手动触发」。本次应得到 `[100, 150)` 和 `[150, 200)`。设为 1 关闭分片。
2. 在「分片批次」查看本中心的进度、吞吐、在途和失败数。点击「停止派发」可停止领取后续片，已受理的片继续收尾，下一周期仍会触发。批次进度保存在内存中。
3. 中心配置数据源并开启自动建表后，在「执行历史」点击「查看同批」核对每片的状态和日志。补跑前确认原分片数、业务参数及幂等性，再选「手动触发 → 仅补跑单片」。补跑使用当前定义并创建新批次。

调整分片数仅影响后续触发。重启刷新注解或重新注册动态任务可能覆盖在线修改。大批次请先评估[并发、重试和历史采样](docs/operations.md#分片批次)。

## 节点部署

在示例的 `@Easy4jSchedule` 中增加 `dispatch = true`，两端都启用 `@EnableEasy4jSchedule` 并部署上述组件。默认共用 JDBC 注册库，Worker 另设 `easy4j.schedule.role=WORKER`。同机运行可给 Worker 设置 `easy4j.schedule.port=19011`，避开中心的默认端口 19010。启动后在「工作节点」确认 `order.scan` 已上线。

### 切换 Worker 注册中心
两端引入 `com.alibaba.nacos:nacos-client` 并设置 `easy4j.schedule.register-type=NACOS`，可沿用 Easy4j 启动连接。参见[连接与命名空间](docs/operations.md#切换-worker-注册中心)。无可用节点时上例会在中心执行，停发全部节点也会触发回退。

## 动态创建任务和分发参数
中心可注入 `Easy4jScheduler`，通过 `new JobInfo().setShardCount(4)` 配置具名 Handler 的分片数。仅允许远端执行时同时设置 `dispatch=true` 和 `workerOnly=true`。参见[动态注册与单次参数覆盖](docs/scheduling.md#动态创建任务和分发参数)。

### 注解任务拆分并传参
若每份工作需要独立任务键或参数，参考[按地区创建报表子任务](docs/scheduling.md#注解任务拆分并传参)。父任务完成只表示提交结束。

### 启动读表并按行分发
[报表示例](docs/scheduling.md#启动读表并按行分发)按业务主键加载 ONCE 和 CRON 计划，Worker 在同一事务中写入结果和完成标记。

### 真实注册中心与数据库联调
[验证指南](docs/operations.md#验证)提供本地 H2 测试命令和 MySQL、PostgreSQL、Nacos 的独立环境配置。
