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

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import io.github.lbkones.sactuator.MetricsFactory;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.pure.io.MimeType;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import io.github.lbkones.common.utils.servletmvc.UParam;
import io.github.lbkones.schedule.console.HistoryCleanupRequest;
import io.github.lbkones.schedule.console.HistoryListing;
import io.github.lbkones.schedule.console.ShardCountRequest;
import io.github.lbkones.schedule.console.ShardStopRequest;
import io.github.lbkones.schedule.console.WorkerDispatchRequest;
import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.quartz.*;
import org.quartz.impl.jdbcjobstore.Constants;
import org.quartz.impl.matchers.GroupMatcher;
import org.quartz.spi.OperableTrigger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static jakarta.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static jakarta.servlet.http.HttpServletResponse.SC_CONFLICT;
import static jakarta.servlet.http.HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
import static jakarta.servlet.http.HttpServletResponse.SC_NOT_FOUND;
import static jakarta.servlet.http.HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE;
import static jakarta.servlet.http.HttpServletResponse.SC_SERVICE_UNAVAILABLE;
import static jakarta.servlet.http.HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE;

/**
 * 提供控制台的 Quartz 任务、触发计划、本机执行、历史分析和工作节点管理。
 * 控制台 Servlet 完成认证后分发请求，按当前应用查找调度组件，不跨请求持有业务状态。
 * 任务列表不展示既有参数，历史参数与日志只在单条执行详情中按需读取。
 */
@Slf4j
public class ScheduleConsoleController {
    private static final String API_PREFIX = "/api/schedule";
    private static final String FROM_PARAM = "from";
    private static final String TO_PARAM = "to";
    private static final String CROSS_SITE = "cross-site";
    private static final int HISTORY_PAGE_SIZE = 20;
    private static final int LIST_LIMIT = 200;
    private static final int PLAN_LIMIT = 16;
    private static final int BODY_LIMIT_KB = 32;
    private static final int BODY_LIMIT = BODY_LIMIT_KB * 1024;

    /**
     * 读取当前应用调度器的任务定义、触发器定义、本机执行和列表计数。
     *
     * @return 控制台所需快照，模块未启用或读取失败时附带原因
     */
    @UMapping(url = API_PREFIX + "/dashboard", method = MethodType.GET)
    public Dashboard dashboard() {
        try {
            Easy4jScheduler api = bean(Easy4jScheduler.class);
            if (api == null) {
                return unavailable("Quartz 调度器未启用");
            }
            Scheduler scheduler = api.getScheduler();
            SchedulerMetaData metadata = scheduler.getMetaData();
            var jobKeys = scheduler.getJobKeys(GroupMatcher.anyJobGroup());
            var triggerKeys = scheduler.getTriggerKeys(GroupMatcher.anyTriggerGroup());
            DispatchCenter center = bean(DispatchCenter.class);
            var jobs = new ArrayList<Definition>();
            for (JobKey key : jobKeys.stream().sorted().limit(LIST_LIMIT).toList()) {
                JobDetail detail = scheduler.getJobDetail(key);
                if (detail != null) {
                    jobs.add(definition(detail, center));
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
            log.warn("读取 调度快照失败", e);
            return unavailable("读取 调度快照失败，请检查服务端日志");
        }
    }

    /**
     * 从触发器的下一次待调度时间起计算有限数量的计划点。计算使用副本和已配置的 Quartz 日历。
     *
     * @param name 触发器名称
     * @param group 触发器分组
     * @return 计划点和当前触发器状态，触发器已删除时说明原因
     */
    @UMapping(url = API_PREFIX + "/plan", method = MethodType.GET)
    public Plan plan(@UParam("name") String name, @UParam("group") String group) {
        try {
            Easy4jScheduler api = bean(Easy4jScheduler.class);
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
            log.warn("读取 调度触发计划失败", e);
            return new Plan(false, "读取触发计划失败", null, List.of());
        }
    }

    /**
     * 采集当前进程中已经注册的 Easy4j Schedule 累计指标，耗时转换为毫秒。
     *
     * @return 当前采样，尚未注册的测量项为空
     */
    @UMapping(url = API_PREFIX + "/metrics", method = MethodType.GET)
    public MetricsSample metrics() {
        var metrics = MetricsFactory.getInstance();
        var count = metrics.getCounter(ScheduleConstants.DEFAULT_METRIC_COUNT_NAME);
        var errors = metrics.getCounter(ScheduleConstants.DEFAULT_METRIC_EXCEPTION_COUNT_NAME);
        var timer = metrics.getTimer(ScheduleConstants.DEFAULT_METRIC_TIME_NAME);
        return new MetricsSample(SystemClock.now(), count == null ? null : count.count(),
                errors == null ? null : errors.count(), timer == null ? null : timer.count(),
                timer == null ? null : timer.totalTime(TimeUnit.MILLISECONDS),
                timer == null ? null : timer.max(TimeUnit.MILLISECONDS));
    }

    /**
     * 保留原有的历史查询入口，不限定分片批次。
     *
     * @param jobId 可空的完整任务键
     * @param handler 可空的处理器名称
     * @param workerId 可空的节点标识
     * @param status 可空的执行结果
     * @param from 可空的分发时间下界，包含，单位毫秒
     * @param to 可空的分发时间上界，不包含，单位毫秒
     * @param page 页号，从 1 开始，缺省取第一页
     * @param response 接收查询状态
     * @return 历史摘要或可公开的错误
     */
    public Object history(String jobId, String handler, String workerId, String status,
                          Long from, Long to, Integer page, HttpServletResponse response) {
        return history(jobId, handler, workerId, status, from, to, page, null, response);
    }

    /**
     * 分页查询当前中心的执行流水，按本次查询的控制台上限限制每页记录数。
     *
     * @param jobId 完整任务键，可空
     * @param handler 处理器名称，可空
     * @param workerId 工作节点标识，可空
     * @param status 执行结果，可空
     * @param from 分发时间下界，包含该纪元毫秒，可空
     * @param to 分发时间上界，不含该纪元毫秒，可空
     * @param page 从 1 开始的页号，默认为 1
     * @param batchId 分片批次号，非空时只查询本批次
     * @param response 用于设置不可用或查询失败状态
     * @return 分页摘要与当前保留天数，失败时返回可公开的错误
     */
    @UMapping(url = API_PREFIX + "/history", method = MethodType.GET)
    public Object history(@UParam("jobId") String jobId,
                          @UParam("handler") String handler,
                          @UParam("workerId") String workerId,
                          @UParam("status") String status,
                          @UParam(FROM_PARAM) Long from,
                          @UParam(TO_PARAM) Long to,
                          @UParam("page") Integer page,
                          @UParam("batchId") String batchId,
                          HttpServletResponse response) {
        if ((page != null && page < 1) || (from != null && to != null && from >= to)) {
            return failure(response, SC_BAD_REQUEST, "页码必须为正数，开始时间必须早于结束时间");
        }
        return readHistory(response, history -> {
            /*
             * 仅查询执行流水时读取控制台配置，下一次翻页即可使用刷新后的限制。
             */
            int limit = Easy4j.getConsoleProperties().getMaxPageSize();
            int size = Math.max(1, Math.min(HISTORY_PAGE_SIZE, limit));
            var result = history.page(jobId, handler, workerId, status, from, to,
                    page == null ? 1 : page, size, batchId);
            return new HistoryListing(result, history.getRetentionDays());
        });
    }

    /**
     * 读取一次执行的详细信息。流水可能已被后台清理，禁止用空键回退到其他记录。
     *
     * @param executionId 执行流水标识，不能为空
     * @param response 用于阻止参数和日志被缓存并返回 HTTP 状态
     * @return 选定的执行明细，找不到时返回 404 提示
     */
    @UMapping(url = API_PREFIX + "/history-detail", method = MethodType.GET)
    public Object historyDetail(@UParam("executionId") String executionId, HttpServletResponse response) {
        response.setHeader(SysConstant.CACHE_CONTROL, SysConstant.CACHE_NO_STORE);
        if (StrUtil.isBlank(executionId)) {
            return failure(response, SC_BAD_REQUEST, "缺少执行流水 ID");
        }
        return readHistory(response, history -> {
            var detail = history.detail(executionId);
            return detail == null ? failure(response, SC_NOT_FOUND, "执行明细不存在或已清理") : detail;
        });
    }

    /**
     * 按分发时间统计全部执行及处理器排行，避免用当前页的数据推断全局成功率。
     *
     * @param from 分发时间下界，包含该纪元毫秒，可空
     * @param to 分发时间上界，不含该纪元毫秒，可空
     * @param response 用于设置查询失败状态
     * @return 共享历史库的聚合结果，失败时返回可公开的错误
     */
    @UMapping(url = API_PREFIX + "/history-stats", method = MethodType.GET)
    public Object historyStats(@UParam(FROM_PARAM) Long from, @UParam(TO_PARAM) Long to, HttpServletResponse response) {
        if (from != null && to != null && from >= to) {
            return failure(response, SC_BAD_REQUEST, "开始时间必须早于结束时间");
        }
        return readHistory(response, history -> history.stats(from, to));
    }

    /**
     * 在当前应用已启用明细存储时执行查询，内部存储异常只在服务端记录。
     *
     * @param response 用于设置错误状态
     * @param query 在可用的历史服务上执行的只读操作
     * @return 查询结果，未启用或出错时返回失败提示
     */
    private Object readHistory(HttpServletResponse response, Function<JobHistory, ?> query) {
        try {
            JobHistory history = bean(JobHistory.class);
            if (history == null || !history.isAvailable()) {
                return failure(response, SC_SERVICE_UNAVAILABLE, "任务执行历史未启用，请检查调度中心的明细存储配置");
            }
            return query.apply(history);
        } catch (RuntimeException e) {
            log.warn("读取 调度执行历史失败", e);
            return failure(response, SC_INTERNAL_SERVER_ERROR, "读取执行历史失败，请检查服务端日志");
        }
    }

    /**
     * 按调度中心当前保留策略手动清除过期流水。浏览器传入的天数仅用于确认策略没有改变。
     *
     * @param request 包含弹窗展示的保留天数的同源 JSON 请求
     * @param response 用于设置校验或清理失败状态
     * @return 实际清理条数或操作失败原因
     */
    @UMapping(url = API_PREFIX + "/history-cleanup", method = MethodType.POST)
    public Action cleanup(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, HistoryCleanupRequest.class, (api, input) -> {
            JobHistory history = bean(JobHistory.class);
            if (history == null || !history.isAvailable() || history.getRetentionDays() <= 0) {
                return failure(response, SC_SERVICE_UNAVAILABLE, "未启用执行历史清理");
            }
            if (input.getRetentionDays() == null || input.getRetentionDays() != history.getRetentionDays()) {
                return failure(response, SC_CONFLICT, "保留策略已变化，请刷新后重新确认");
            }
            int removed = history.cleanup();
            return new Action(true, "已清理 " + removed + " 条过期执行明细");
        });
    }

    /**
     * 直接读取本中心正在执行和近期结束的批次。进度统计不依赖历史数据库，也不受采样影响。
     *
     * @param response 用于禁止缓存或标记当前应用未启用中心
     * @return 批次统计列表或可公开的错误
     */
    @UMapping(url = API_PREFIX + "/shard-batches", method = MethodType.GET)
    public Object shardBatches(HttpServletResponse response) {
        response.setHeader(SysConstant.CACHE_CONTROL, SysConstant.CACHE_NO_STORE);
        DispatchCenter center = bean(DispatchCenter.class);
        return center == null ? failure(response, SC_SERVICE_UNAVAILABLE, "当前应用未启用任务分发中心")
                : center.shardBatches();
    }

    /**
     * 仅停止指定批次后续派发，已受理的业务和该任务后续触发器均保持原状。
     *
     * @param request 含唯一批次号的同源 JSON 请求
     * @param response 接收输入校验和批次状态对应的 HTTP 状态
     * @return 是否成功发出停止请求
     */
    @UMapping(url = API_PREFIX + "/shard-stop", method = MethodType.POST)
    public Action stopShardBatch(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, ShardStopRequest.class, (api, input) -> {
            if (StrUtil.isBlank(input.getBatchId())) {
                throw new IllegalArgumentException("请指定要停止的分片批次");
            }
            DispatchCenter center = bean(DispatchCenter.class);
            if (center == null) {
                return failure(response, SC_SERVICE_UNAVAILABLE, "当前应用未启用任务分发中心");
            }
            return center.stopShardBatch(input.getBatchId())
                    ? new Action(true, "已停止后续派发，已受理分片继续执行")
                    : failure(response, SC_CONFLICT, "本中心已无该批次待派发的分片，请刷新列表");
        });
    }

    /**
     * 读取当前中心可见的工作节点，包括已暂停分发且心跳仍有效的节点。
     *
     * @param response 用于设置分发服务不可用或注册中心访问失败状态
     * @return 节点压力、执行计数与处理器列表，失败时返回可公开的错误
     */
    @UMapping(url = API_PREFIX + "/workers", method = MethodType.GET)
    public Object workers(HttpServletResponse response) {
        try {
            DispatchCenter center = bean(DispatchCenter.class);
            return center == null ? failure(response, SC_SERVICE_UNAVAILABLE, "当前应用未启用任务分发中心") : center.workers();
        } catch (RuntimeException e) {
            log.warn("读取 调度工作节点失败", e);
            return failure(response, SC_INTERNAL_SERVER_ERROR, "读取工作节点失败，请检查注册中心");
        }
    }

    /**
     * 按节点标识设置后续分发开关。显式提交目标状态，以便重复请求保持同一结果。
     *
     * @param request 含节点标识和目标分发状态的同源 JSON 请求
     * @param response 用于设置请求校验与更新失败状态
     * @return 设置结果，节点已经下线时提示刷新
     */
    @UMapping(url = API_PREFIX + "/worker-dispatch", method = MethodType.POST)
    public Action setWorkerDispatch(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, WorkerDispatchRequest.class, (api, input) -> {
            if (StrUtil.isBlank(input.getNodeId()) || input.getEnabled() == null) {
                return failure(response, SC_BAD_REQUEST, "请指定工作节点及目标分发状态");
            }
            DispatchCenter center = bean(DispatchCenter.class);
            if (center == null) {
                return failure(response, SC_SERVICE_UNAVAILABLE, "当前应用未启用任务分发中心");
            }
            try {
                center.setEnabled(input.getNodeId(), input.getEnabled());
                return new Action(true, input.getEnabled() ? "已恢复分发" : "已暂停分发，已接收的任务继续执行");
            } catch (IllegalStateException e) {
                log.warn("更新 调度节点分发状态失败", e);
                return failure(response, SC_CONFLICT, "工作节点已不可用，请刷新后重试");
            }
        });
    }

    /**
     * 提交一次任务执行。参数只用于这次手动触发，不修改持久任务定义。
     *
     * @param request 包含任务键和可选 JSON 参数的请求
     * @param response 用于返回操作结果对应的 HTTP 状态
     * @return 本次提交是否被 Quartz 接受
     */
    @UMapping(url = API_PREFIX + "/trigger", method = MethodType.POST)
    public Action trigger(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, TriggerRequest.class, (api, input) -> {
            JobKey key = jobKey(input.job());
            JobDetail detail = api.getScheduler().getJobDetail(key);
            if (detail == null) {
                return failure(response, SC_NOT_FOUND, "任务已不存在");
            }
            JobDataMap parameters = new JobDataMap();
            if (input.parameters() != null) {
                input.parameters().forEach((name, value) -> {
                    if (StrUtil.isBlank(name) || ScheduleJobProcessor.MANAGED_JOB_DATA_KEYS.contains(name)
                            || name.startsWith(Constants.DEFAULT_TABLE_PREFIX)) {
                        throw new IllegalArgumentException("参数名为空或属于 Quartz 保留字段");
                    }
                    parameters.put(name, value);
                });
            }
            /*
             * 单片补跑必须显式携带原总数。将编号写入本次触发器，不能污染周期任务定义。
             * 执行时还会校验一次，覆盖提交与取得 Quartz 工作线程之间的配置变更。
             */
            if (input.shardIndex() != null || input.expectedShardCount() != null) {
                if (input.shardIndex() == null || input.expectedShardCount() == null) {
                    throw new IllegalArgumentException("单片补跑需要同时提供分片编号和原分片数");
                }
                int count = ShardInfo.count(detail);
                if (count == 1 || count != input.expectedShardCount()) {
                    return failure(response, SC_CONFLICT, "分片配置已变化或未开启分片，请刷新任务");
                }
                if (input.shardIndex() < 0 || input.shardIndex() >= count) {
                    throw new IllegalArgumentException("分片编号应在 0 到 " + (count - 1) + " 之间");
                }
                parameters.put(ScheduleConstants.SHARD_INDEX, input.shardIndex());
                parameters.put(ScheduleConstants.EXPECTED_SHARD_COUNT, count);
            }
            api.startJob(key, parameters);
            return new Action(true, "已提交手动触发");
        });
    }

    /**
     * 修改可保留的受管任务定义，触发时间与已经启动的分片批次保持不变。
     *
     * @param request 包含任务键、原分片数及新分片数的同源 JSON 请求
     * @param response 接收输入校验、定义冲突及写入结果状态
     * @return 是否已变更任务定义
     */
    @UMapping(url = API_PREFIX + "/shards", method = MethodType.POST)
    public Action shards(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, ShardCountRequest.class, (api, input) -> {
            JobKey key = jobKey(input.getJob());
            if (input.getExpectedShardCount() == null || input.getShardCount() == null) {
                throw new IllegalArgumentException("请提供原分片数和新分片数");
            }
            if (!api.checkJobExists(key)) {
                return failure(response, SC_NOT_FOUND, "任务已不存在");
            }
            if (bean(DispatchCenter.class) == null
                    || !api.updateShardCount(key, input.getShardCount(), input.getExpectedShardCount())) {
                return failure(response, SC_CONFLICT, "任务不支持修改分片或原分片数已变化，请刷新任务");
            }
            return new Action(true, "分片设置已保存，从下次触发生效");
        });
    }

    /**
     * 更新指定任务的 Cron，可将没有设置初始化延时的固定间隔触发器转换为 Cron。
     *
     * @param request 包含任务键、触发器键和新表达式的请求
     * @param response 用于返回操作结果对应的 HTTP 状态
     * @return 表达式是否已应用到该触发器
     */
    @UMapping(url = API_PREFIX + "/cron", method = MethodType.POST)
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
                return failure(response, SC_NOT_FOUND, "该任务的触发器已不存在");
            }
            /*
             * 初始化延时只能配合固定间隔，显式配置零毫秒也要保留该约束。
             * Quartz 手动触发会创建一次性的 SimpleTrigger，同样不能转换为持续调度。
             */
            if (trigger instanceof SimpleTrigger && trigger.getJobDataMap().containsKey(ScheduleConstants.DELAY)) {
                return failure(response, SC_CONFLICT, "触发器已设置初始化延时 delay，只支持固定间隔，不能改为 Cron");
            }
            boolean repeating = trigger instanceof SimpleTrigger simple && simple.getRepeatCount() != 0
                    && simple.getRepeatInterval() > 0;
            if (!(trigger instanceof CronTrigger) && !repeating) {
                return failure(response, SC_CONFLICT, "该触发器类型不支持修改为 Cron");
            }
            return api.replaceCronTrigger(key, expression) ? new Action(true, "Cron 已更新")
                    : failure(response, SC_CONFLICT, "触发器已变化，请刷新后重试");
        });
    }

    /**
     * 向本机指定执行发送协作式取消。使用触发实例 ID 避免影响同一任务的其他执行。
     *
     * @param request 包含触发实例 ID 和目标调度器实例 ID 的请求
     * @param response 用于返回操作结果对应的 HTTP 状态
     * @return 任务是否收到取消请求
     */
    @UMapping(url = API_PREFIX + "/cancel", method = MethodType.POST)
    public Action cancel(HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, CancelRequest.class, (api, input) -> {
            Scheduler scheduler = api.getScheduler();
            if (!scheduler.getSchedulerInstanceId().equals(input.schedulerInstanceId())) {
                return failure(response, SC_CONFLICT, "请求未到达运行此任务的节点，请刷新列表");
            }
            if (StrUtil.isBlank(input.fireInstanceId())) {
                throw new IllegalArgumentException("缺少触发实例 ID");
            }
            for (JobExecutionContext context : scheduler.getCurrentlyExecutingJobs()) {
                if (context.getFireInstanceId().equals(input.fireInstanceId())) {
                    if (!interruptible(context.getJobInstance())) {
                        return failure(response, SC_CONFLICT, "该执行不支持协作式中断");
                    }
                    if (scheduler.interrupt(input.fireInstanceId())) {
                        return new Action(true, "已发送取消请求，任务需要响应中断后才会退出");
                    }
                    break;
                }
            }
            return failure(response, SC_NOT_FOUND, "执行已结束或已不在当前节点");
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
        if (contentType == null
                || !MimeType.APPLICATION_JSON.getBaseMimeType()
                        .equalsIgnoreCase(contentType.split(SP.SEMICOLON, 2)[0].trim())
                || CROSS_SITE.equalsIgnoreCase(request.getHeader(SysConstant.SEC_FETCH_SITE))) {
            return failure(response, SC_UNSUPPORTED_MEDIA_TYPE, "请发送同源 JSON 请求");
        }
        try {
            byte[] body = request.getInputStream().readNBytes(BODY_LIMIT + 1);
            if (body.length > BODY_LIMIT) {
                return failure(response, SC_REQUEST_ENTITY_TOO_LARGE, "请求参数不能超过 " + BODY_LIMIT_KB + " KB");
            }
            T input = JacksonUtil.getMapper().readerFor(inputType)
                    .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(body);
            Easy4jScheduler api = bean(Easy4jScheduler.class);
            if (api == null || api.getScheduler().isShutdown()) {
                return failure(response, SC_SERVICE_UNAVAILABLE, "Quartz 调度器未启用或已关闭");
            }
            if (input == null) {
                return failure(response, SC_BAD_REQUEST, "请求体不能为空");
            }
            return operation.apply(api, input);
        } catch (IOException | JacksonException e) {
            return failure(response, SC_BAD_REQUEST, "JSON 请求格式不正确");
        } catch (IllegalArgumentException e) {
            return failure(response, SC_BAD_REQUEST, e.getMessage());
        } catch (UnableToInterruptJobException e) {
            log.debug("调度执行拒绝中断", e);
            return failure(response, SC_CONFLICT, "任务无法响应中断，请刷新执行状态");
        } catch (SchedulerException | RuntimeException e) {
            log.warn("调度控制台操作失败", e);
            return failure(response, SC_INTERNAL_SERVER_ERROR, "调度操作失败，请检查服务端日志");
        }
    }

    /**
     * 从请求所属 Spring 容器查找可选调度组件，兼容未部署分发或历史服务的应用。
     *
     * @param <T> 调度组件类型
     * @param type 本次操作所需的组件
     * @return 已启用的组件，缺省时为空
     */
    private <T> T bean(Class<T> type) {
        var context = Easy4j.currentApplicationContext();
        return context == null ? null : context.getBeanProvider(type).getIfAvailable();
    }

    /**
     * 映射任务定义，只展示标识和执行规则。
     *
     * @param job Quartz 持久任务明细
     * @param center 当前任务分发中心，可空，展示实际生效的路由
     * @return 可展示的任务定义，不包含已有参数值
     */
    private Definition definition(JobDetail job, DispatchCenter center) {
        JobDataMap data = job.getJobDataMap();
        String method = data.getString(ScheduleConstants.JOB_CLASS_METHOD);
        String type = method == null ? data.getString(RoutingJob.DELEGATE_CLASS)
                : data.getString(ScheduleConstants.JOB_CLASS);
        boolean registered = data.containsKey(RoutingJob.DELEGATE_CLASS) && center != null;
        return new Definition(key(job.getKey()), job.getDescription(),
                StrUtil.blankToDefault(type, job.getJobClass().getName()), method,
                job.isDurable(), job.isConcurrentExecutionDisallowed(), job.requestsRecovery(),
                job.isPersistJobDataAfterExecution(),
                registered ? center.isDispatch(job.getKey()) : Boolean.TRUE.equals(data.get(ScheduleConstants.DISPATCH)),
                registered ? center.handler(job.getKey()) : data.getString(ScheduleConstants.HANDLER),
                ShardInfo.count(job), center != null && ShardInfo.editable(job));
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
        String type = cron != null ? Constants.TTYPE_CRON
                : simple != null ? Constants.TTYPE_SIMPLE : trigger.getClass().getSimpleName();
        Long delay = simple != null && trigger.getJobDataMap().containsKey(ScheduleConstants.DELAY)
                ? trigger.getJobDataMap().getLongValue(ScheduleConstants.DELAY) : null;
        return new Schedule(key(trigger.getKey()), key(trigger.getJobKey()), type, state.name(),
                trigger.getDescription(), cron == null ? null : cron.getCronExpression(),
                cron == null ? null : cron.getTimeZone().getID(), simple == null ? null : simple.getRepeatInterval(),
                simple == null ? null : simple.getRepeatCount(), simple == null ? null : simple.getTimesTriggered(),
                millis(trigger.getStartTime()), millis(trigger.getEndTime()), millis(trigger.getPreviousFireTime()),
                millis(trigger.getNextFireTime()), trigger.getCalendarName(), trigger.getPriority(),
                trigger.getMisfireInstruction(), delay);
    }

    /**
     * 读取当前执行及支持的操作。
     *
     * @param context 当前 任务执行上下文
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
        return job instanceof RoutingJob wrapped ? wrapped.hasInterruptibleDelegate()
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
        Action apply(Easy4jScheduler api, T input) throws SchedulerException;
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
     * @param dispatch 本次采样是否启用分发
     * @param handler 当前路由的处理器名称，可空
     * @param shardCount 任务定义的分片数，1 表示单次执行
     * @param shardEditable 当前应用是否允许在线修改该任务的分片数
     */
    public record Definition(Key key, String description, String className, String method, boolean durable,
                             boolean serial, boolean recovery, boolean persistData,
                             boolean dispatch, String handler, int shardCount, boolean shardEditable) {
        /**
         * 兼容已提供分发路由但未提供分片信息的调用方。
         *
         * @param key 任务键
         * @param description 任务描述，可空
         * @param className 业务执行类
         * @param method 目标方法，可空
         * @param durable 是否持久保留任务
         * @param serial 是否同键串行
         * @param recovery 是否请求恢复执行
         * @param persistData 是否保存执行数据
         * @param dispatch 是否开启远程分发
         * @param handler 处理器名，可空
         */
        public Definition(Key key, String description, String className, String method, boolean durable,
                          boolean serial, boolean recovery, boolean persistData, boolean dispatch, String handler) {
            this(key, description, className, method, durable, serial, recovery, persistData, dispatch, handler, 1, false);
        }

        /**
         * 保留原控制台任务定义构造入口，未提供路由信息时展示为本地执行。
         *
         * @param key 任务键
         * @param description 任务说明，可空
         * @param className 业务执行类
         * @param method 目标方法，类任务时为空
         * @param durable 是否在没有触发器时保留
         * @param serial 是否要求同键串行
         * @param recovery 是否请求失败转移时恢复执行
         * @param persistData 是否保存任务数据
         */
        public Definition(Key key, String description, String className, String method, boolean durable,
                          boolean serial, boolean recovery, boolean persistData) {
            this(key, description, className, method, durable, serial, recovery, persistData, false, null);
        }
    }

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
     * @param delayMillis 固定间隔任务声明的初始化延时，单位毫秒，未设置时为空
     */
    public record Schedule(Key key, Key job, String type, String state, String description, String cron, String zone,
                           Long intervalMillis, Integer repeatCount, Integer timesTriggered, Long startAt, Long endAt,
                           Long previousAt, Long nextAt, String calendar, int priority, int misfire, Long delayMillis) {
        /**
         * 保留原触发规则构造入口，旧快照的初始化延时为未配置。
         *
         * @param key 触发器键
         * @param job 所属任务键
         * @param type 触发器类型
         * @param state 调度状态
         * @param description 触发器说明，可空
         * @param cron Cron 表达式，可空
         * @param zone 时区，可空
         * @param intervalMillis 固定间隔毫秒数，可空
         * @param repeatCount 重复次数，可空，负数表示持续重复
         * @param timesTriggered 累计触发次数，可空
         * @param startAt 触发器生效时间，纪元毫秒
         * @param endAt 结束时间，纪元毫秒，可空
         * @param previousAt 上一次触发时间，纪元毫秒，可空
         * @param nextAt 下一次计划时间，纪元毫秒，可空
         * @param calendar 关联日历名，可空
         * @param priority 触发优先级
         * @param misfire 错过触发策略编号
         */
        public Schedule(Key key, Key job, String type, String state, String description, String cron, String zone,
                        Long intervalMillis, Integer repeatCount, Integer timesTriggered, Long startAt, Long endAt,
                        Long previousAt, Long nextAt, String calendar, int priority, int misfire) {
            this(key, job, type, state, description, cron, zone, intervalMillis, repeatCount, timesTriggered,
                    startAt, endAt, previousAt, nextAt, calendar, priority, misfire, null);
        }
    }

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
     * @param shardIndex 从 0 开始的补跑编号，为空时执行所有分片
     * @param expectedShardCount 单片补跑时必填的原分片数
     */
    public record TriggerRequest(Key job, Map<String, Object> parameters, Integer shardIndex, Integer expectedShardCount) {
        /**
         * 保留原手动触发入口，默认执行当前任务的所有分片。
         *
         * @param job 非空的任务键
         * @param parameters 单次触发的业务参数，可空
         */
        public TriggerRequest(Key job, Map<String, Object> parameters) {
            this(job, parameters, null, null);
        }
    }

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
