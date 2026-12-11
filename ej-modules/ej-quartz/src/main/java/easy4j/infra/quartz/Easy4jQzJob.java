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

import java.lang.annotation.*;

/**
 * 标记由 Easy4j 自动注册的 Quartz 任务类或方法，并配置任务及其触发器。
 */
@Target({ElementType.TYPE,ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Easy4jQzJob {

    /**
     * 任务名称（默认使用类名）
     */
    String name() default "";

    /**
     * 任务组名（默认"DEFAULT"）
     */
    String group() default "DEFAULT";

    /**
     * Cron表达式（与fixedRate二选一）
     */
    String cron() default "";

    /**
     * 固定间隔时间（毫秒），与cron二选一
     * 尽量使用 cron表达式
     */
    long fixedRate() default -1;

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
     * 任务描述
     */
    String description() default "";


    /**
     * 是否打印日志
     */
    boolean printLog() default true;

    /**
     * Count指标名称
     */
    String metricCountName() default QzConstant.DEFAULT_METRIC_QUARTZ_COUNT_NAME;

    /**
     * Count指标注释
     */
    String metricCountDesc() default "quartz job exe count static";

    /**
     * Time指标名称
     */
    String metricTimeName() default QzConstant.DEFAULT_METRIC_QUARTZ_TIME_NAME;

    /**
     * Time指标注释
     */
    String metricTimeDesc() default "quartz job exe cost time";

    /**
     * 时区 默认上海
     */
    String timeZone() default "Asia/Shanghai";

    /**
     * 重启刷新，一般是刷新cron表达式和周期时间，默认刷新
     */
    boolean restartRefresh() default true;
}
