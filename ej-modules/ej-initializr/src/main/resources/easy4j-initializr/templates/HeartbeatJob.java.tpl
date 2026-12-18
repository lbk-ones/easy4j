package {{package}}.job;

import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.ShardInfo;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobLog;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.springframework.stereotype.Component;

/**
 * 演示中心本机任务和工作节点处理器如何读取本次触发的分片。
 * 默认每次触发只记录一条心跳。调整分片数后，各片独立记录，组件不保留跨执行的状态。
 */
@Slf4j
@Component
public class HeartbeatJob {

    /**
     * 启动后延时五秒首次执行，之后每分钟执行一次。
     * 在中心本机运行时从 Quartz 上下文取出当前分片，分片数可在运维控制台调整。
     *
     * @param context Quartz 为当前触发提供的执行上下文
     */
    @Easy4jSchedule(
            name = "heartbeat",
            fixedRate = 60_000,
            delay = 5_000,
            handler = "sample.heartbeat"
    )
    public void schedule(JobExecutionContext context) {
        log.debug("本机触发任务 {}", context.getJobDetail().getKey());
        recordHeartbeat(ShardInfo.current(context));
    }

    /**
     * 开启分发后，Worker 和中心回退处理器都通过任务快照取得分片。
     *
     * @param task 中心下发的本次执行上下文，包含分片信息和业务参数
     */
    @Easy4jTaskHandler("sample.heartbeat")
    public void heartbeat(TaskContext task) {
        recordHeartbeat(task.getShardInfo());
    }

    /**
     * 同时写入应用日志和控制台执行详情。改为处理业务数据时，
     * 可通过 {@code shard.matches(id)} 筛选归属当前分片的数值主键。
     *
     * @param shard 本次执行的分片快照，普通任务的编号为 0、总数为 1
     */
    private void recordHeartbeat(ShardInfo shard) {
        String message = "定时任务心跳已执行";
        if (shard.shardCount() > 1) {
            message += "，批次=" + shard.batchId()
                    + "，分片编号=" + shard.shardIndex()
                    + "，分片总数=" + shard.shardCount();
        }
        log.info(message);
        JobLog.log(message);
    }
}
