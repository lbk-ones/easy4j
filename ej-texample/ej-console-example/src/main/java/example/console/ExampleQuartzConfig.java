package example.console;

import easy4j.infra.quartz.Easy4jQzScheduler;
import easy4j.infra.quartz.JobInfo;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 为控制台准备一条可观察的定时任务。
 */
@Configuration
public class ExampleQuartzConfig {
    @Bean
    public ApplicationRunner exampleJob(Easy4jQzScheduler scheduler) {
        return args -> scheduler.scheduleJob(new JobInfo()
                .setJobName("console-example-job")
                .setJobGroup("console-example")
                .setJobClass(ExampleJob.class)
                .setCronTab("0 0/1 * * * ?"));
    }

    /**
     * 空任务只用于演示，不执行任何业务操作。
     */
    public static class ExampleJob implements Job {
        @Override
        public void execute(JobExecutionContext context) {
            // 控制台可以查看任务状态和下次执行时间。
        }
    }
}
