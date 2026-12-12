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

import easy4j.infra.quartz.Easy4jQzJob;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
/**
 * 为控制台准备一条可观察的定时任务。
 */
@Slf4j
public class ExampleQuartzConfig {

    @Easy4jQzJob(name = "test",group = "test-group", cron = "0 0/1 * * * ?",description = "这是测试任务",printLog = false)
    public void exampleJob(JobExecutionContext context) {
//      log.info("job ---> 0 0/1 * * * ?");
    }

    @Easy4jQzJob(name = "test2",group = "test-group", cron = "0 0/2 * * * ?",description = "这是测试任务2",printLog = false)
    public void exampleJob2(JobExecutionContext context) {
//        log.info("job2 ---> 0 0/2 * * * ?");
    }

}
