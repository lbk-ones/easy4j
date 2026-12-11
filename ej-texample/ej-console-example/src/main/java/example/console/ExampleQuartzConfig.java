/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package example.console;

import easy4j.infra.quartz.Easy4jQzScheduler;
import easy4j.infra.quartz.JobInfo;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 为控制台准备一条可观察的定时任务。
 */
@Configuration
@Profile("!redis-demo")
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
