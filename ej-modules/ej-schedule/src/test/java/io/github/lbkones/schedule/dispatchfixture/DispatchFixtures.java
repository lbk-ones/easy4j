package io.github.lbkones.schedule.dispatchfixture;

import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.EnableEasy4jSchedule;
import io.github.lbkones.schedule.ShardInfo;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobLog;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 使用同一份业务代码启动两个独立容器，通过不同实例的收件箱辨别实际执行位置。
 */
@EnableEasy4jSchedule
public class DispatchFixtures {

    public final CountDownLatch release = new CountDownLatch(1);
    public final LinkedBlockingQueue<String> received = new LinkedBlockingQueue<>();
    public final LinkedBlockingQueue<TaskContext> shards = new LinkedBlockingQueue<>();
    public final LinkedBlockingQueue<ShardInfo> localShards = new LinkedBlockingQueue<>();

    /**
     * 仅由测试手动触发。中间一片要求立即重试时，验证其余分片继续执行且不会重放整批。
     *
     * @param context 由 Quartz 管理的同一批次上下文
     * @throws JobExecutionException 编号为 1 且要求模拟失败时发出重试指令
     */
    @Easy4jSchedule(name = "parts", group = "test", cron = "0 0 8 1 1 ? 2099",
            shardCount = 3, allowConcurrent = false)
    public void partition(JobExecutionContext context) throws JobExecutionException {
        ShardInfo shard = ShardInfo.current(context);
        localShards.add(shard);
        JobLog.log("本机分片 " + shard.shardIndex());
        if (shard.shardIndex() == 1 && context.getMergedJobDataMap().containsKey("fail")) {
            throw new JobExecutionException("测试单片失败", true);
        }
    }

    /**
     * 记录每个处理器看到的分片及参数。首轮并发执行时用闩锁占满 Worker，以验证后续片的派发顺序。
     *
     * @param task 当前节点独有的分片快照
     * @throws InterruptedException 关闭应用时中断等待
     */
    @Easy4jTaskHandler("order.partition")
    public void handleShard(TaskContext task) throws InterruptedException {
        shards.add(task);
        JobLog.log("处理分片 " + task.getShardIndex());
        if (task.getParameters().containsKey("hold")) {
            release.await(15, TimeUnit.SECONDS);
        }
        if (task.getParameters().containsKey("fail") && task.getShardIndex() == 1) {
            throw new IllegalArgumentException("第二片处理失败");
        }
    }

    /**
     * 以较长初始化延时避免定时与手动触发竞争。
     *
     * @param context 包含本次参数的 Quartz 上下文
     */
    @Easy4jSchedule(name = "orders", group = "test", fixedRate = 60000, delay = 60000,
            dispatch = true, handler = "order.sync", allowConcurrent = false)
    public void start(JobExecutionContext context) {
        JobLog.log("本地调度方法");
        received.add("original");
    }

    /**
     * 同一业务名在两端均可执行，验证远端分发和停发后的本机回退。
     *
     * @param context 远程传输或本机生成的任务快照
     */
    @Easy4jTaskHandler("order.sync")
    public void sync(TaskContext context) {
        JobLog.log("订单 " + context.getParameters().get("id"));
        received.add(context.getExecutionId());
    }

    /**
     * 等待测试释放当前节点的唯一工作槽，复现超时后才回传成功的场景。
     *
     * @param task 用于定位当前占用工作槽的执行流水
     * @throws InterruptedException 应用停止时等待被中断
     */
    @Easy4jTaskHandler("order.hold")
    public void hold(TaskContext task) throws InterruptedException {
        received.add(task.getExecutionId());
        release.await(15, TimeUnit.SECONDS);
    }

    /**
     * 模拟热切换后的业务失败，验证异常日志和节点指标回传。
     */
    @Easy4jTaskHandler("order.fail")
    public void fail() {
        throw new IllegalStateException("订单执行失败");
    }
}
