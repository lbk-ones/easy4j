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
package easy4j.infra.quartz.demo;

import easy4j.infra.common.annotations.Desc;
import easy4j.infra.quartz.Easy4jQzJob;
import org.quartz.JobExecutionContext;

@Desc("这个类可以不纳入spring管理，当然纳入也没有问题")
public class MethodJob {

    @Easy4jQzJob(
            name = "demo1",
            group = "DEMO_GROUP",
            cron = "0/6 * * * * ?",
            description = "demo1方法示例定时任务"
    )
    public void test(JobExecutionContext context) {
        System.out.println("测试方法任务调度");

    }

    @Easy4jQzJob(
            name = "demo2",
            group = "DEMO_GROUP",
            cron = "0/8 * * * * ?",
            description = "demo2方法示例定时任务"
    )
    public void test2(JobExecutionContext context) {

        System.out.println("测试222方法示例定时任务2");

    }

}
