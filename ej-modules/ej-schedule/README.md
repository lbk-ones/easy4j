# Easy4j Schedule 调度与任务分发

先在单机验证任务，再按数据范围拆片交给 Worker。分片数、进度、停发和补跑由[运维控制台](../ej-console/README.md)管理。

## 调度架构
![Quartz 触发任务，中心按分片派发，Worker 执行并回传结果](docs/architecture.svg)

[放大架构图](docs/architecture.svg) · [分片算法](docs/shard-algorithms.md) · [S3 任意键分片与断点续扫](docs/s3-scan.md) · [任务开发](docs/scheduling.md) · [部署与运维](docs/operations.md)

## 接入

本仓使用 Easy4j 3.0.0、Java 17、Quartz 2.5.2。确认有 `io.github.lbk-ones:ej-schedule` 和 `org.quartz-scheduler:quartz`，缺哪个补哪个。可用[初始化器](../ej-initializr/README.md#在控制台验证任务分片)生成示例。

配置类加 `io.github.lbkones.schedule.EnableEasy4jSchedule` 注解，组件放同包或子包。默认 `CENTER`，无主库地址用内存调度。下例 5 秒后首次触发，之后每分钟一批。

```java
import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.ShardInfo;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobLog;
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

**业务必须按片查询**。每片调用一次入口。上例本机依次执行 4 片，首片为 0，范围 `[100, 125)`。片数与节点数无关，默认 1，最大 16,777,216。

1. 中心启用 `ej-console`，在「任务调度 → 任务定义」将 `order.OrderTasks_rundaily` 改为 2 片并手动触发，核对 `[100, 150)` 和 `[150, 200)`。改为 1 关闭分片。
2. 「分片批次」只显示本中心内存进度。停止派发不影响已受理片及后续周期。
3. 中心配置数据源并启用自动建表后，在「执行历史 → 查看同批」核对各片。确认原片数、参数和幂等性后，选「手动触发 → 仅补跑单片」，使用当前定义创建新批次。

调整分片数仅影响后续触发。重启刷新注解或重新注册动态任务可能覆盖在线修改。大批次请先评估[并发、重试和历史采样](docs/operations.md#分片批次)。

## 节点部署

注解加 `dispatch=true`，两端启用 `@EnableEasy4jSchedule` 并部署上述组件。默认共用 JDBC 注册库。Worker 设 `easy4j.schedule.role=WORKER`，同机另设 `easy4j.schedule.port=19011` 避开默认 19010。在「工作节点」确认 `order.scan` 上线。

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
