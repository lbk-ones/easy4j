package easy4j.infra.schedule.dispatchfixture;

import easy4j.infra.schedule.Easy4jSchedule;
import easy4j.infra.schedule.Easy4jTaskHandler;
import easy4j.infra.schedule.EnableEasy4jSchedule;
import easy4j.infra.schedule.handler.TaskContext;
import easy4j.infra.schedule.history.JobLog;
import org.quartz.JobExecutionContext;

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
