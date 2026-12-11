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
package easy4j.infra.quartz;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;
import org.quartz.Job;
import org.quartz.JobDataMap;
import org.quartz.TriggerKey;

import java.util.Date;

@Data
@Schema(description = "任务信息")
@Accessors(chain = true)
public class JobInfo {
    /**
     * 任务名称 一般是任务定义ID
     */
    @Schema(description = "任务名称 一般是任务定义ID")
    private String jobName;
    /**
     * 任务组
     */
    @Schema(description = "任务组 一般是业务类型标识，或者项目标识")
    private String jobGroup;
    /**
     * 任务类
     */
    @Schema(description = "任务类")
    private Class<? extends Job> jobClass;
    /**
     * 任务开始时间
     */
    @Schema(description = "任务开始时间")
    private Date startDate;
    /**
     * 任务结束时间，如果不设置那么就不会结束
     */
    @Schema(description = "任务结束时间，如果不设置那么就不会结束")
    private Date endDate;

    /**
     * cron表达式
     */
    @Schema(description = "cron表达式")
    private String cronTab;

    /**
     * 时区
     */
    @Schema(description = "时区")
    private String timeZone = "Asia/Shanghai";

    /**
     * 任务传递参数
     */
    @Schema(description = "任务传递参数")
    private JobDataMap jobDataMap;

    /**
     * 任务下一次执行时间
     */
    @Schema(description = "任务下一次执行时间")
    private Date nextState;

    @Schema(description = "任务上一次执行时间")
    private Date lastState;

    /**
     * 任务状态
     */
    @Schema(description = "任务状态")
    private Easy4jQzScheduler.JobStatus status;

    /**
     * 内部使用
     */
    private TriggerKey triggerKey;
}
