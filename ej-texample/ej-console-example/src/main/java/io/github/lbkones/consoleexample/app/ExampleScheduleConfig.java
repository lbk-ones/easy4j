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
package io.github.lbkones.consoleexample.app;

import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobLog;
import org.quartz.JobExecutionContext;

/**
 * 示例应用默认本地执行，可通过配置中心将第一条任务切换到同名处理器。
 * 工作节点复用此类时只登记处理器，不创建触发器。
 */
public class ExampleScheduleConfig {

    /**
     * 本机执行时直接记录当前调度键，便于从控制台定位。
     *
     * @param context 当前任务的 Quartz 上下文
     */
    @Easy4jSchedule(name = "test", group = "test-group", cron = "0 0/1 * * * ?",
            handler = "example.report", description = "可切换分发的报表任务", printLog = false)
    public void exampleJob(JobExecutionContext context) {
        JobLog.log("中心执行 " + context.getJobDetail().getKey());
    }

    /**
     * 分发处理器使用稳定名称，无需执行端了解原调度方法。
     *
     * @param task 当前执行流水和业务参数
     */
    @Easy4jTaskHandler("example.report")
    public void report(TaskContext task) {
        JobLog.log("处理报表流水 " + task.getExecutionId());
    }

    /**
     * 演示本机 Cron 周期任务。
     *
     * @param context 本次触发上下文
     */
    @Easy4jSchedule(name = "test2", group = "test-group", cron = "0 0/2 * * * ?",
            description = "本机周期任务", printLog = false)
    public void exampleJob2(JobExecutionContext context) {
        JobLog.log("本次计划时间 " + context.getScheduledFireTime());
    }
}
