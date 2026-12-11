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

import com.fasterxml.jackson.databind.DeserializationFeature;
import easy4j.infra.actuator.MetricsFactory;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.UMapping;
import easy4j.infra.common.utils.servletmvc.UParam;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.quartz.*;
import org.quartz.impl.matchers.GroupMatcher;
import org.quartz.spi.OperableTrigger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 提供控制台的 Quartz 任务、触发器、计划和本机执行快照。
 * 变更操作由控制台 Servlet 完成认证后分发，既有任务参数值留在调度器中。
 */
@Slf4j
public class QuartzConsoleController {
    private static final int LIST_LIMIT = 200;
    private static final int PLAN_LIMIT = 16;
    private static final int BODY_LIMIT = 32 * 1024;

    /**
     * 读取当前应用调度器的任务定义、触发器定义、本机执行和列表计数。
     *
     * @return 控制台所需快照，模块未启用或读取失败时附带原因
     */
    @UMapping(url = "/api/quartz/dashboard", method = MethodType.GET)
    public Dashboard dashboard() {
        try {
            Easy4jQzScheduler api = schedulerApi();
            if (api == null) {
                return unavailable("Quartz 调度器未启用");
            }
            Scheduler scheduler = api.getScheduler();
            SchedulerMetaData metadata = scheduler.getMetaData();
            var jobKeys = scheduler.getJobKeys(GroupMatcher.anyJobGroup());
            var triggerKeys = scheduler.getTriggerKeys(GroupMatcher.anyTriggerGroup());
            var jobs = new ArrayList<Definition>();
            for (JobKey key : jobKeys.stream().sorted().limit(LIST_LIMIT).toList()) {
                JobDetail detail = scheduler.getJobDetail(key);
                if (detail != null) {
                    jobs.add(definition(detail));
                }
            }
            var triggers = new ArrayList<Schedule>();
            for (TriggerKey key : triggerKeys.stream().sorted().limit(LIST_LIMIT).toList()) {
                Trigger trigger = scheduler.getTrigger(key);
                if (trigger != null) {
                    triggers.add(schedule(trigger, scheduler.getTriggerState(key)));
                }
            }
            var running = scheduler.getCurrentlyExecutingJobs();
            long sampledAt = SystemClock.now();
            return new Dashboard(true, null, sampledAt, metadata.getSchedulerName(), metadata.getSchedulerInstanceId(),
                    metadata.isJobStoreClustered(), metadata.isInStandbyMode(), metadata.isShutdown(),
                    metadata.getThreadPoolSize(), metadata.getNumberOfJobsExecuted(), jobKeys.size(), triggerKeys.size(),
                    running.size(), LIST_LIMIT, jobs, triggers,
                    running.stream().limit(LIST_LIMIT).map(context -> execution(context, sampledAt)).toList());
        } catch (SchedulerException | RuntimeException e) {
            log.warn("读取 QRTZ 调度快照失败", e);
            return unavailable("读取 QRTZ 调度快照失败，请检查服务端日志");
        }
    }

    /**
     * 从触发器的下一次待调度时间起计算有限数量的计划点。计算使用副本和已配置的 Quartz 日历。
     *
     * @param name 触发器名称
     * @param group 触发器分组
     * @return 计划点和当前触发器状态，触发器已删除时说明原因
     */
    @UMapping(url = "/api/quartz/plan", method = MethodType.GET)
    public Plan plan(@UParam("name") String name, @UParam("group") String group) {
        try {
            Easy4jQzScheduler api = schedulerApi();
            if (api == null) {
                return new Plan(false, "Quartz 调度器未启用", null, List.of());
            }
            Scheduler scheduler = api.getScheduler();
            TriggerKey key = triggerKey(new Key(name, group));
            Trigger trigger = scheduler.getTrigger(key);
            if (trigger == null) {
                return new Plan(false, "触发器已不存在", null, List.of());
            }
            String state = scheduler.getTriggerState(key).name();
            if (!(trigger instanceof OperableTrigger operable) || trigger.getNextFireTime() == null) {
                return new Plan(true, null, state, List.of());
            }
            Calendar calendar = trigger.getCalendarName() == null ? null : scheduler.getCalendar(trigger.getCalendarName());
            var times = TriggerUtils.computeFireTimes(operable, calendar, PLAN_LIMIT);
            return new Plan(true, null, state, times.stream().map(Date::getTime).toList());
        } catch (IllegalArgumentException e) {
            return new Plan(false, e.getMessage(), null, List.of());
        } catch (SchedulerException | RuntimeException e) {
            log.warn("读取 QRTZ 触发计划失败", e);
            return new Plan(false, "读取触发计划失败", null, List.of());
        }
    }

    /**
     * 采集当前进程中已经注册的 Easy4j Quartz 累计指标，耗时转换为毫秒。
     *
     * @return 当前采样，尚未注册的测量项为空
     */
    @UMapping(url = "/api/quartz/metrics", method = MethodType.GET)
    public MetricsSample metrics() {
        var metrics = MetricsFactory.getInstance();
        var count = metrics.getCounter(QzConstant.DEFAULT_METRIC_QUARTZ_COUNT_NAME);
        var errors = metrics.getCounter(QzConstant.DEFAULT_METRIC_QUARTZ_EXCEPTION_COUNT_NAME);
        var timer = metrics.getTimer(QzConstant.DEFAULT_METRIC_QUARTZ_TIME_NAME);
        return new MetricsSample(SystemClock.now(), count == null ? null : count.count(),
                errors == null ? null : errors.count(), timer == null ? null : timer.count(),
                timer == null ? null : timer.totalTime(TimeUnit.MILLISECONDS),
                timer == null ? null : timer.max(TimeUnit.MILLISECONDS));
    }

    /**
     * 提交一次任务执行。参数只用于这次手动触发，不修改持久任务定义。
     *
     * @param request 包含任务键和可选 JSON 参数的请求
     * @param response 用于返回操作结果对应的 HTTP 状态
     * @return 本次提交是否被 Quartz 接受
     */
    @UMapping(url = "/api/quartz/trigger", method = MethodType.POST)
    public Action trigger(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, TriggerRequest.class, (api, input) -> {
            JobKey key = jobKey(input.job());
            if (!api.checkJobExists(key)) {
                return failure(response, 404, "任务已不存在");
            }
            JobDataMap parameters = new JobDataMap();
            if (input.parameters() != null) {
                input.parameters().forEach((name, value) -> {
                    if (StrUtil.isBlank(name) || QuartzJobProcessor.MANAGED_JOB_DATA_KEYS.contains(name)
                            || name.startsWith("QRTZ_")) {
                        throw new IllegalArgumentException("参数名为空或属于 Quartz 保留字段");
                    }
                    parameters.put(name, value);
                });
            }
            api.startJob(key, parameters);
            return new Action(true, "已提交手动触发");
        });
    }

    /**
     * 更新属于指定任务的 Cron 或固定间隔触发器。
     *
     * @param request 包含任务键、触发器键和新表达式的请求
     * @param response 用于返回操作结果对应的 HTTP 状态
     * @return 表达式是否已应用到该触发器
     */
    @UMapping(url = "/api/quartz/cron", method = MethodType.POST)
    public Action cron(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, CronRequest.class, (api, input) -> {
            JobKey job = jobKey(input.job());
            TriggerKey key = triggerKey(input.trigger());
            String expression = StrUtil.trim(input.expression());
            if (!api.isValidCronExpression(expression)) {
                throw new IllegalArgumentException("请输入有效的 Quartz Cron 表达式");
            }
            Trigger trigger = api.getScheduler().getTrigger(key);
            if (trigger == null || !job.equals(trigger.getJobKey())) {
                return failure(response, 404, "该任务的触发器已不存在");
            }
            /*
             * Quartz 手动触发会创建一次性的 SimpleTrigger，不能把它转换为持续调度。
             */
            boolean repeating = trigger instanceof SimpleTrigger simple && simple.getRepeatCount() != 0
                    && simple.getRepeatInterval() > 0;
            if (!(trigger instanceof CronTrigger) && !repeating) {
                return failure(response, 409, "该触发器类型不支持修改为 Cron");
            }
            return api.replaceCronTrigger(key, expression) ? new Action(true, "Cron 已更新")
                    : failure(response, 409, "触发器已变化，请刷新后重试");
        });
    }

    /**
     * 向本机指定执行发送协作式取消。使用触发实例 ID 避免影响同一任务的其他执行。
     *
     * @param request 包含触发实例 ID 和目标调度器实例 ID 的请求
     * @param response 用于返回操作结果对应的 HTTP 状态
     * @return 任务是否收到取消请求
     */
    @UMapping(url = "/api/quartz/cancel", method = MethodType.POST)
    public Action cancel(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, CancelRequest.class, (api, input) -> {
            Scheduler scheduler = api.getScheduler();
            if (!scheduler.getSchedulerInstanceId().equals(input.schedulerInstanceId())) {
                return failure(response, 409, "请求未到达运行此任务的节点，请刷新列表");
            }
            if (StrUtil.isBlank(input.fireInstanceId())) {
                throw new IllegalArgumentException("缺少触发实例 ID");
            }
            for (JobExecutionContext context : scheduler.getCurrentlyExecutingJobs()) {
                if (context.getFireInstanceId().equals(input.fireInstanceId())) {
                    if (!interruptible(context.getJobInstance())) {
                        return failure(response, 409, "该执行不支持协作式中断");
                    }
                    if (scheduler.interrupt(input.fireInstanceId())) {
                        return new Action(true, "已发送取消请求，任务需要响应中断后才会退出");
                    }
                    break;
                }
            }
            return failure(response, 404, "执行已结束或已不在当前节点");
        });
    }

    /**
     * 在已认证的 Servlet 请求中读取有限大小的 JSON，再执行选定的调度操作。
     *
     * @param <T> 与操作对应的请求类型
     * @param request 当前调度写入请求
     * @param response 用于设置失败状态的响应
     * @param inputType 允许 JSON 绑定的请求类型
     * @param operation 验证并执行调度操作的回调
     * @return 写入成功信息或可公开的失败提示
     */
    private <T> Action mutate(HttpServletRequest request, HttpServletResponse response, Class<T> inputType,
                              Operation<T> operation) {
        String contentType = request.getContentType();
        if (contentType == null || !"application/json".equalsIgnoreCase(contentType.split(";", 2)[0].trim())
                || "cross-site".equalsIgnoreCase(request.getHeader("Sec-Fetch-Site"))) {
            return failure(response, 415, "请发送同源 JSON 请求");
        }
        try {
            byte[] body = request.getInputStream().readNBytes(BODY_LIMIT + 1);
            if (body.length > BODY_LIMIT) {
                return failure(response, 413, "请求参数不能超过 32 KB");
            }
            T input = JacksonUtil.getMapper().readerFor(inputType)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(body);
            Easy4jQzScheduler api = schedulerApi();
            if (api == null || api.getScheduler().isShutdown()) {
                return failure(response, 503, "Quartz 调度器未启用或已关闭");
            }
            if (input == null) {
                return failure(response, 400, "请求体不能为空");
            }
            return operation.apply(api, input);
        } catch (IOException e) {
            return failure(response, 400, "JSON 请求格式不正确");
        } catch (IllegalArgumentException e) {
            return failure(response, 400, e.getMessage());
        } catch (UnableToInterruptJobException e) {
            log.debug("QRTZ 执行拒绝中断", e);
            return failure(response, 409, "任务无法响应中断，请刷新执行状态");
        } catch (SchedulerException | RuntimeException e) {
            log.warn("QRTZ 控制台操作失败", e);
            return failure(response, 500, "调度操作失败，请检查服务端日志");
        }
    }

    /**
     * 从请求所属 Spring 容器查找调度器。
     *
     * @return 已启用的调度入口，缺省时为空
     */
    private Easy4jQzScheduler schedulerApi() {
        var context = Easy4j.currentApplicationContext();
        return context == null ? null : context.getBeanProvider(Easy4jQzScheduler.class).getIfAvailable();
    }

    /**
     * 映射任务定义，只展示标识和执行规则。
     *
     * @param job Quartz 持久任务明细
     * @return 可展示的任务定义，不包含已有参数值
     */
    private Definition definition(JobDetail job) {
        JobDataMap data = job.getJobDataMap();
        String method = data.getString(QzConstant.QUARTZ_JOB_CLASS_METHOD);
        String type = method == null ? data.getString(NonConcurrentJob.DELEGATE_CLASS)
                : data.getString(QzConstant.QUARTZ_JOB_CLASS);
        return new Definition(key(job.getKey()), job.getDescription(),
                StrUtil.blankToDefault(type, job.getJobClass().getName()), method,
                job.isDurable(), job.isConcurrentExecutionDisallowed(), job.requestsRecovery(),
                job.isPersistJobDataAfterExecution());
    }

    /**
     * 映射触发器规则和最近的触发时间。
     *
     * @param trigger Quartz 触发器定义
     * @param state 当前触发器状态
     * @return 可展示的触发器定义
     */
    private Schedule schedule(Trigger trigger, Trigger.TriggerState state) {
        CronTrigger cron = trigger instanceof CronTrigger found ? found : null;
        SimpleTrigger simple = trigger instanceof SimpleTrigger found ? found : null;
        String type = cron != null ? "CRON" : simple != null ? "SIMPLE" : trigger.getClass().getSimpleName();
        return new Schedule(key(trigger.getKey()), key(trigger.getJobKey()), type, state.name(),
                trigger.getDescription(), cron == null ? null : cron.getCronExpression(),
                cron == null ? null : cron.getTimeZone().getID(), simple == null ? null : simple.getRepeatInterval(),
                simple == null ? null : simple.getRepeatCount(), simple == null ? null : simple.getTimesTriggered(),
                millis(trigger.getStartTime()), millis(trigger.getEndTime()), millis(trigger.getPreviousFireTime()),
                millis(trigger.getNextFireTime()), trigger.getCalendarName(), trigger.getPriority(), trigger.getMisfireInstruction());
    }

    /**
     * 读取当前执行及支持的操作。
     *
     * @param context 当前 Quartz 执行上下文
     * @param nowMillis 当前采样时间，单位毫秒
     * @return 本机执行条目
     */
    private Execution execution(JobExecutionContext context, long nowMillis) {
        return new Execution(context.getFireInstanceId(), key(context.getJobDetail().getKey()),
                key(context.getTrigger().getKey()), millis(context.getScheduledFireTime()), context.getFireTime().getTime(),
                Math.max(0, nowMillis - context.getFireTime().getTime()), context.getRefireCount(), context.isRecovering(),
                interruptible(context.getJobInstance()));
    }

    /**
     * 判断当前执行是否实际支持 Quartz 中断。
     *
     * @param job 本次执行的任务对象
     * @return 支持协作式中断时为 true
     */
    private boolean interruptible(Job job) {
        return job instanceof NonConcurrentJob wrapped ? wrapped.hasInterruptibleDelegate()
                : job instanceof InterruptableJob;
    }

    /**
     * 将 Quartz 键映射为前端可独立传回名称与组名的结构。
     *
     * @param source Quartz 任务键或触发器键
     * @return 由原名称与组名组成的键
     */
    private static Key key(org.quartz.utils.Key<?> source) {
        return new Key(source.getName(), source.getGroup());
    }

    /**
     * 检查并构造完整任务键。
     *
     * @param input 客户端选择的任务键
     * @return Quartz 任务键
     * @throws IllegalArgumentException 缺少名称或分组
     */
    private static JobKey jobKey(Key input) {
        requireKey(input);
        return JobKey.jobKey(input.name(), input.group());
    }

    /**
     * 检查并构造完整触发器键。
     *
     * @param input 客户端选择的触发器键
     * @return Quartz 触发器键
     * @throws IllegalArgumentException 缺少名称或分组
     */
    private static TriggerKey triggerKey(Key input) {
        requireKey(input);
        return TriggerKey.triggerKey(input.name(), input.group());
    }

    /**
     * 验证写入及查询所需的完整键。
     *
     * @param input 待验证的键，可空
     * @throws IllegalArgumentException 缺少名称或分组
     */
    private static void requireKey(Key input) {
        if (input == null || StrUtil.isBlank(input.name()) || StrUtil.isBlank(input.group())) {
            throw new IllegalArgumentException("名称和分组不能为空");
        }
    }

    /**
     * 转换可空时间。
     *
     * @param date Quartz 时间，可空
     * @return 纪元毫秒，空时间返回 null
     */
    private static Long millis(Date date) {
        return date == null ? null : date.getTime();
    }

    /**
     * 写入失败状态并返回前端可显示的结果。
     *
     * @param response 当前响应
     * @param status HTTP 失败状态
     * @param message 可公开的提示
     * @return 相同提示对应的操作失败结果
     */
    private static Action failure(HttpServletResponse response, int status, String message) {
        response.setStatus(status);
        return new Action(false, message);
    }

    /**
     * 创建不可用快照。
     *
     * @param message 可公开的原因
     * @return 带原因的空快照
     */
    private static Dashboard unavailable(String message) {
        return new Dashboard(false, message, SystemClock.now(), null, null, false, false, false,
                0, 0, 0, 0, 0, LIST_LIMIT, List.of(), List.of(), List.of());
    }

    /**
     * 一项已认证的 Quartz 控制台写入操作。
     *
     * @param <T> 允许绑定的请求类型
     */
    @FunctionalInterface
    private interface Operation<T> {
        /**
         * 验证并执行操作。
         *
         * @param api 当前应用的调度入口
         * @param input 已绑定的请求体
         * @return 写入操作的结果
         * @throws SchedulerException Quartz 操作失败
         */
        Action apply(Easy4jQzScheduler api, T input) throws SchedulerException;
    }

    /**
     * 使用独立字段传递 Quartz 完整键。
     *
     * @param name 键名称
     * @param group 键分组
     */
    public record Key(String name, String group) {}

    /**
     * 控制台的任务定义。
     *
     * @param key 完整任务键
     * @param description 任务描述，可空
     * @param className 业务执行类
     * @param method 方法级任务的目标方法，可空
     * @param durable 是否在没有触发器时保留
     * @param serial 是否要求同键串行
     * @param recovery 是否请求失败转移时恢复执行
     * @param persistData 是否保存执行后的任务数据
     */
    public record Definition(Key key, String description, String className, String method, boolean durable,
                             boolean serial, boolean recovery, boolean persistData) {}

    /**
     * Quartz 触发器的规则和当前执行进度。
     *
     * @param key 完整触发器键
     * @param job 所属任务键
     * @param type 触发器类型
     * @param state 当前状态
     * @param description 触发器描述，可空
     * @param cron Cron 表达式，仅 Cron 触发器提供
     * @param zone Cron 时区，可空
     * @param intervalMillis 固定间隔毫秒数，可空
     * @param repeatCount 重复次数，-1 表示不限，可空
     * @param timesTriggered 简单触发器累计触发次数，可空
     * @param startAt 开始时间，纪元毫秒
     * @param endAt 结束时间，纪元毫秒，可空
     * @param previousAt 上一次触发时间，纪元毫秒，可空
     * @param nextAt 下一次计划触发时间，纪元毫秒，可空
     * @param calendar Quartz 日历名称，可空
     * @param priority 同时触发时使用的优先级
     * @param misfire Quartz 错过触发策略编号
     */
    public record Schedule(Key key, Key job, String type, String state, String description, String cron, String zone,
                           Long intervalMillis, Integer repeatCount, Integer timesTriggered, Long startAt, Long endAt,
                           Long previousAt, Long nextAt, String calendar, int priority, int misfire) {}

    /**
     * 当前 JVM 中的一次实际执行。
     *
     * @param id 触发实例 ID
     * @param job 任务键
     * @param trigger 本次触发器键
     * @param plannedAt 计划执行时间，纪元毫秒，可空
     * @param startedAt 实际开始时间，纪元毫秒
     * @param elapsedMillis 已运行毫秒数
     * @param refires 立即重试次数
     * @param recovering 是否是失败恢复执行
     * @param cancellable 当前执行是否可发送中断
     */
    public record Execution(String id, Key job, Key trigger, Long plannedAt, long startedAt, long elapsedMillis,
                            int refires, boolean recovering, boolean cancellable) {}

    /**
     * 调度定义和执行快照。
     *
     * @param available 当前调度器是否可读取
     * @param message 不可用原因，可空
     * @param sampledAt 读取时间，纪元毫秒
     * @param schedulerName 调度器名称
     * @param instanceId 本地调度器实例 ID
     * @param clustered 是否是集群调度器
     * @param standby 是否处于待机
     * @param shutdown 是否已关闭
     * @param workers 配置的工作线程数
     * @param executed 本调度器实例执行计数
     * @param jobCount 任务键数
     * @param triggerCount 触发器键数
     * @param runningCount 当前实例在运行的执行数
     * @param limit 每种列表返回的上限
     * @param jobs 任务定义
     * @param triggers 触发器定义
     * @param running 当前实例的执行
     */
    public record Dashboard(boolean available, String message, long sampledAt, String schedulerName, String instanceId,
                            boolean clustered, boolean standby, boolean shutdown, int workers, int executed, int jobCount,
                            int triggerCount, int runningCount, int limit, List<Definition> jobs,
                            List<Schedule> triggers, List<Execution> running) {}

    /**
     * 触发计划。
     *
     * @param available 触发器是否可读取
     * @param message 读取失败原因，可空
     * @param state 触发器当前状态，可空
     * @param times 按计划顺序排列的纪元毫秒
     */
    public record Plan(boolean available, String message, String state, List<Long> times) {}

    /**
     * 复用现有 Micrometer 指标的进程级采样。
     *
     * @param sampledAt 采样时间，纪元毫秒
     * @param attempts 累计开始次数，可空
     * @param errors 累计异常次数，可空
     * @param timed 耗时累计样本数，可空
     * @param totalMillis 累计耗时毫秒数，可空
     * @param maxMillis 当前 Timer 统计窗口中的最大耗时，可空
     */
    public record MetricsSample(long sampledAt, Double attempts, Double errors, Long timed, Double totalMillis,
                                Double maxMillis) {}

    /**
     * 手动触发参数。
     *
     * @param job 任务键
     * @param parameters 本次执行的业务参数，可空
     */
    public record TriggerRequest(Key job, Map<String, Object> parameters) {}

    /**
     * 修改 Cron 的输入。
     *
     * @param job 任务键
     * @param trigger 选中的触发器键
     * @param expression 新的 Cron 表达式
     */
    public record CronRequest(Key job, Key trigger, String expression) {}

    /**
     * 取消指定执行的输入。
     *
     * @param fireInstanceId 本次执行的触发实例 ID
     * @param schedulerInstanceId 运行该任务的节点实例 ID
     */
    public record CancelRequest(String fireInstanceId, String schedulerInstanceId) {}

    /**
     * 写入操作结果。
     *
     * @param success 操作是否被接受
     * @param message 可向调用方显示的说明
     */
    public record Action(boolean success, String message) {}
}
