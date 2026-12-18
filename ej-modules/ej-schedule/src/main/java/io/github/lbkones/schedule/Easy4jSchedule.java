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

import io.github.lbkones.pure.text.SP;
import org.quartz.Scheduler;

import java.lang.annotation.*;

/**
 * 以 Quartz 类任务或方法声明一个调度计划。周期任务沿用原有的任务键和并发约定。
 * 开启分发后由中心选择节点，节点只通过业务名称查找处理器。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Easy4jSchedule {

    /**
     * 指定任务键的名称部分，方法任务会在名称前拼接类型名和方法名。
     *
     * @return 类任务留空时使用类的简单名，方法任务必填
     */
    String name() default SP.EMPTY;

    /**
     * 指定调度分组，和实际名称共同确定唯一的任务键。
     *
     * @return 默认使用 Quartz 的 DEFAULT 分组
     */
    String group() default Scheduler.DEFAULT_GROUP;

    /**
     * 指定带秒的 Quartz 表达式，支持 Spring 占位符。
     *
     * @return 非空时优先于固定间隔，不能与延时共用
     */
    String cron() default SP.EMPTY;

    /**
     * 指定重复执行的固定间隔。
     *
     * @return 正数毫秒，未配置时为 -1
     */
    long fixedRate() default ScheduleConstants.UNSET_MILLIS;

    /**
     * 指定固定间隔任务的初始化延时。调度器启动后首次等待该时长，后续按 fixedRate 重复。
     *
     * @return 非负毫秒数，仅能与正数 fixedRate 一起使用，-1 表示未设置
     */
    long delay() default ScheduleConstants.UNSET_MILLIS;

    /**
     * 控制是否由分发中心为每次触发查找工作节点。
     *
     * @return 默认在调度中心直接执行原任务
     */
    boolean dispatch() default false;

    /**
     * 指定处理器的唯一业务名称，可由任务级配置动态覆盖。
     *
     * @return 分发时使用的名称，留空时使用实际任务名
     */
    String handler() default SP.EMPTY;

    /**
     * 指定一次触发需要处理的分片总数。本机任务和远端处理器均需按从零开始的分片编号
     * 自行划分业务数据，避免不同分片重复处理同一条记录。
     *
     * @return 取值为 1 到 {@value ScheduleConstants#MAX_SHARD_COUNT}，默认 1 表示不分片
     */
    int shardCount() default 1;

    /**
     * 是否允许同一个 Quartz JobKey（任务名和分组）的不同触发重叠执行，默认 true。
     * 设为 false 时，单节点内同一任务串行执行。在共享同一 JDBC JobStore 的同名 Quartz 集群中，
     * 同一个 JobKey 在所有节点上合计最多执行一个实例。不同 JobKey 和独立调度器各自调度。
     * 默认值沿用 Quartz 对任务类的原生限制，包括类上已有的 DisallowConcurrentExecution。
     * 对已持久化的任务修改此项后，默认在重启刷新任务时生效。
     *
     * @return 允许重叠时返回 {@code true}，要求同一任务串行时返回 {@code false}
     */
    boolean allowConcurrent() default true;

    /**
     * 任务描述。
     *
     * @return 空字符串表示无描述
     */
    String description() default SP.EMPTY;

    /**
     * 控制框架执行日志。
     *
     * @return 默认打印执行日志
     */
    boolean printLog() default true;

    /**
     * 设置执行计数指标。
     *
     * @return 默认计数指标名
     */
    String metricCountName() default ScheduleConstants.DEFAULT_METRIC_COUNT_NAME;

    /**
     * 设置计数指标说明。
     *
     * @return 计数指标描述
     */
    String metricCountDesc() default ScheduleConstants.DEFAULT_METRIC_COUNT_DESC;

    /**
     * 设置耗时指标。
     *
     * @return 默认耗时指标名
     */
    String metricTimeName() default ScheduleConstants.DEFAULT_METRIC_TIME_NAME;

    /**
     * 设置耗时指标说明。
     *
     * @return 耗时指标描述
     */
    String metricTimeDesc() default ScheduleConstants.DEFAULT_METRIC_TIME_DESC;

    /**
     * 设置 Cron 时区。
     *
     * @return 默认使用上海时区
     */
    String timeZone() default ScheduleConstants.DEFAULT_TIME_ZONE;

    /**
     * 设置重启时是否刷新已持久化的任务定义。
     *
     * @return 默认同步注解配置
     */
    boolean restartRefresh() default true;
}
