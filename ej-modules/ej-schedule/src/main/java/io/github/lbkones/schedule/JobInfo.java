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
package io.github.lbkones.schedule;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;
import org.quartz.Job;
import org.quartz.JobDataMap;
import org.quartz.TriggerKey;

import java.util.Date;

/**
 * 通过调度 API 注册的运行时任务。指定业务处理器时无需提供 Quartz 任务类，
 * 提交后由调度器持有任务定义，单次触发参数不修改本对象。
 */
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
     * 动态任务使用的唯一业务名称，和 jobClass 二选一。
     */
    @Schema(description = "动态任务处理器名称")
    private String handler;

    /**
     * 仅在填写处理器时生效，关闭时在中心本机查找同名处理器。
     */
    @Schema(description = "是否将动态任务交给工作节点")
    private boolean dispatch;

    /**
     * 限制具名动态任务只能由 Worker 执行，需同时启用 dispatch。
     * 无节点时一次性任务在等待期限内延后触发，周期任务保留后续计划。
     */
    @Schema(description = "仅允许 Worker 执行，默认允许中心回退")
    private boolean workerOnly;

    /**
     * 动态处理器默认允许同一任务键的多次触发重叠。关闭后由 Quartz 按任务键串行执行批次，
     * 同一批次内的远程分片仍可并行。直接指定原生任务类时以类上的 Quartz 注解为准。
     */
    @Schema(description = "是否允许同键的动态处理器任务并发触发，默认允许")
    private boolean allowConcurrent = true;

    /**
     * 动态任务只有通过处理器名注册时才支持分片，编号从零开始。
     * 查询注解任务时，返回 Quartz 持久化定义在查询时的分片总数。
     */
    @Schema(description = "任务分片总数，默认 1 表示不分片")
    private int shardCount = 1;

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
    private String timeZone = ScheduleConstants.DEFAULT_TIME_ZONE;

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
    private Easy4jScheduler.JobStatus status;

    /**
     * 内部使用
     */
    private TriggerKey triggerKey;
}
