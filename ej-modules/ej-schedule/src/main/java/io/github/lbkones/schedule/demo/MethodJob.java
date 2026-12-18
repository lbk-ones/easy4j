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

import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.schedule.Easy4jSchedule;
import org.quartz.JobExecutionContext;

/**
 * 演示普通类声明的方法任务，实例没有共享业务状态。
 */
@Desc("这个类可以不纳入spring管理，当然纳入也没有问题")
public class MethodJob {
    private static final String CRON_JOB = "demo1";
    private static final String FIXED_RATE_JOB = "demo2";
    private static final String CRON = "0/6 * * * * ?";
    private static final long INTERVAL_MILLIS = 8_000L;
    private static final long INITIAL_DELAY_MILLIS = 2_000L;

    /**
     * 按 Cron 触发第一项业务。
     *
     * @param context 当前触发上下文
     */
    @Easy4jSchedule(
            name = CRON_JOB,
            group = DemoJob.GROUP,
            cron = CRON,
            description = "demo1方法示例定时任务"
    )
    public void test(JobExecutionContext context) {
        System.out.println("测试方法任务调度");

    }

    /**
     * 演示首次初始化延时和后续固定间隔。
     *
     * @param context 当前触发上下文
     */
    @Easy4jSchedule(
            name = FIXED_RATE_JOB,
            group = DemoJob.GROUP,
            fixedRate = INTERVAL_MILLIS,
            delay = INITIAL_DELAY_MILLIS,
            description = "demo2方法示例定时任务"
    )
    public void test2(JobExecutionContext context) {
        System.out.println("测试222方法示例定时任务2");

    }

}
