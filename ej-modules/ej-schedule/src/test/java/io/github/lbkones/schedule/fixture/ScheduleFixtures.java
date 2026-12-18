package io.github.lbkones.schedule.fixture;

import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.EnableEasy4jSchedule;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.context.annotation.Configuration;

/**
 * 用重叠扫描包、同名不同组的类任务和签名不同的方法任务复现注册边界。
 */
@Configuration(proxyBeanMethods = false)
@EnableEasy4jSchedule(basePackages = {"io.github.lbkones.schedule.fixture", "io.github.lbkones.schedule.fixture"})
public class ScheduleFixtures {
    /**
     * 主组中的类任务，与另一个分组共享同一个名称。
     */
    @Easy4jSchedule(name = "shared", group = "first", fixedRate = 1000)
    public static class First implements Job {
        /**
         * 提供可注册的类任务入口，测试通过任务定义验证注册结果。
         *
         * @param context Quartz 本次触发的上下文
         */
        @Override
        public void execute(JobExecutionContext context) {
        }
    }

    /**
     * 第二个分组中的类任务，使用同名但独立的 Quartz 任务键。
     */
    @Easy4jSchedule(name = "shared", group = "second", fixedRate = 1000)
    public static class Second extends First {
    }

    /**
     * 包含签名错误的方法及一个可接收依赖和 Quartz 异常指令的正常入口。
     */
    public static class Methods {
        private int calls;

        /**
         * 模拟误加注解的签名。扫描器应跳过该定义并继续注册其他方法。
         */
        @Easy4jSchedule(name = "invalid", group = "report.north", fixedRate = 1000)
        public void missingContext() {
        }

        /**
         * 提供三片的初始定义用于重启刷新。直接调用代理时记录次数，并模拟请求 Quartz 立即重试。
         *
         * @param context Quartz 本次触发的上下文
         * @throws JobExecutionException 测试任务请求立即重试
         */
        @Easy4jSchedule(name = "method", group = "report.north", cron = "${report.cron}",
                shardCount = 3, printLog = false)
        public void tick(JobExecutionContext context) throws JobExecutionException {
            calls++;
            throw new JobExecutionException("测试任务要求重试", true);
        }

        /**
         * 返回当前业务 Bean 收到的调用次数，供测试验证代理没有另建实例。
         *
         * @return 当前业务 Bean 的调用次数
         */
        public int calls() {
            return calls;
        }
    }
}
