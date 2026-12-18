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
package io.github.lbkones.schedule.demo;

import io.github.lbkones.schedule.AbstractEasy4jJob;
import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.history.JobLog;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 演示使用独立 Quartz 类任务，每十秒由本机调度器触发。
 */
@Easy4jSchedule(
    name = DemoJob.JOB_NAME,
    group = DemoJob.GROUP,
    cron = DemoJob.CRON,
    description = "示例定时任务"
)
public class DemoJob extends AbstractEasy4jJob {
    static final String GROUP = "DEMO_GROUP";
    static final String JOB_NAME = "demoJob";
    static final String CRON = "0/10 * * * * ?";

    @Autowired
    private DemoService demoService;

    /**
     * 执行本次示例并记录业务日志。
     *
     * @param context 当前触发上下文
     * @throws JobExecutionException 示例业务执行失败
     */
    @Override
    public void executeJob(JobExecutionContext context) throws JobExecutionException {
        demoService.doSomething();
        JobLog.log("示例任务已执行");
    }
}
