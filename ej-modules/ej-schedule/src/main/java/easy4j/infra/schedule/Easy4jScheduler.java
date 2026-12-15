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
package easy4j.infra.schedule;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.SetUtil;
import freemarker.template.utility.DateUtil;
import freemarker.template.utility.UnrecognizedTimeZoneException;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.quartz.*;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.util.ClassUtils;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 管理当前中心的 Quartz 任务，支持按业务处理器名动态注册或直接使用 Quartz 任务类。
 *
 * @author bokun.li
 * @date 2025-09-17
 */
@Getter
@Slf4j
public final class Easy4jScheduler implements DisposableBean {

    private final Scheduler scheduler;

    /**
     * 保存当前容器的调度器实例，随容器销毁停止调度。
     *
     * @param scheduler 当前应用负责管理的 Quartz 调度器
     */
    public Easy4jScheduler(Scheduler scheduler) {
        this.scheduler = scheduler;
    }


    /**
     * 启动调度器，已启动后处于待机的调度器也可通过此方法恢复。
     *
     * @throws SchedulerException Quartz 无法启动或恢复调度器
     */
    public void start() throws SchedulerException {
        if (!scheduler.isStarted() || scheduler.isInStandbyMode()) {
            scheduler.start();
        }
    }


    /**
     * 注册或替换指定任务的 Cron 调度。支持处理器名或原有执行类。
     *
     * @param jobInfo 包含任务键、执行类或处理器名、时间范围和 Cron 的任务信息
     * @throws IllegalArgumentException 执行目标冲突、名称过长或仅限 Worker 的任务配置不全
     * @throws SchedulerException Quartz 无法保存任务或触发器
     * @throws UnrecognizedTimeZoneException 配置的时区无效
     */
    public void scheduleJob(JobInfo jobInfo) throws SchedulerException, UnrecognizedTimeZoneException {
        Date startDate = jobInfo.getStartDate();
        Date endDate = jobInfo.getEndDate();
        validateWorkerOnly(jobInfo);
        String jobName = jobInfo.getJobName();
        String jobGroup = jobInfo.getJobGroup();
        String cronTab = jobInfo.getCronTab();
        String timeZone = jobInfo.getTimeZone();
        if (StrUtil.isBlank(jobName) || StrUtil.isBlank(cronTab)
                || (jobInfo.getJobClass() == null && StrUtil.isBlank(jobInfo.getHandler()))) {
            log.info("跳过定义不完整的周期任务 {}，Cron 为 {}", jobName, cronTab);
            return;
        }
        Date now = new Date();
        if (startDate == null || startDate.before(now)) {
            startDate = now;
        }
        JobKey jobKey = new JobKey(jobName, jobGroup);
        TriggerKey triggerKey = TriggerKey.triggerKey(jobKey.getName(), jobKey.getGroup());
        CronTrigger cronTrigger = TriggerBuilder.newTrigger()
                .withIdentity(triggerKey)
                .startAt(startDate)
                .endAt(endDate)
                .withSchedule(
                        CronScheduleBuilder.cronSchedule(cronTab)
                                .withMisfireHandlingInstructionFireAndProceed()
                                .inTimeZone(DateUtil.getTimeZone(timeZone)))
                .build();
        JobDetail jobDetail = runtimeJob(jobInfo, jobKey, true);
        scheduler.scheduleJob(jobDetail, SetUtil.newHashSet(cronTrigger), true);
    }

    /**
     * 调度一次性任务，省略任务参数时使用空参数表。
     *
     * @param jobInfo 包含任务名、分组、执行类和可选参数的任务信息
     * @throws IllegalArgumentException 执行目标冲突、名称过长或仅限 Worker 的任务配置不全
     * @throws SchedulerException Quartz 无法保存任务或触发器
     */
    public void scheduleTempJob(JobInfo jobInfo) throws SchedulerException {
        validateWorkerOnly(jobInfo);
        String jobName = jobInfo.getJobName();
        String jobGroup = jobInfo.getJobGroup();
        if (StrUtil.isBlank(jobName) || StrUtil.isBlank(jobGroup)
                || (jobInfo.getJobClass() == null && StrUtil.isBlank(jobInfo.getHandler()))) {
            log.info("跳过定义不完整的一次性任务 {}", jobName);
            return;
        }
        JobKey jobKey = new JobKey(jobName, jobGroup);
        TriggerKey triggerKey = TriggerKey.triggerKey(jobKey.getName(), jobKey.getGroup());
        Trigger trigger = TriggerBuilder.newTrigger()
                .withIdentity(triggerKey)
                .startNow()
                .build();
        JobDetail jobDetail = runtimeJob(jobInfo, jobKey, false);
        scheduler.scheduleJob(jobDetail, trigger);
    }


    /**
     * 在检查普通任务的可选字段之前校验强制分发条件，避免缺失处理器时静默跳过。
     *
     * @param info 待注册的周期或一次性定义
     * @throws IllegalArgumentException 强制远端执行却未开启分发、未提供处理器或缺失任务键
     */
    private static void validateWorkerOnly(JobInfo info) {
        if (info.isWorkerOnly() && (!info.isDispatch() || StrUtil.isBlank(info.getHandler())
                || StrUtil.isBlank(info.getJobName()) || StrUtil.isBlank(info.getJobGroup()))) {
            throw new IllegalArgumentException("workerOnly 需要启用 dispatch 并指定 handler、jobGroup 和 jobName");
        }
    }

    /**
     * 构建一次性或周期任务定义。动态任务只持久化稳定的处理器名，不为每个任务扫描业务类型。
     *
     * @param info 调用方提供的任务及参数，类和处理器二选一
     * @param key 实际的任务名称和分组
     * @param durable 周期任务要求在无触发器时仍保留定义
     * @return 用于 Quartz 存储的定义
     * @throws IllegalArgumentException 执行目标冲突或处理器名称过长
     */
    private static JobDetail runtimeJob(JobInfo info, JobKey key, boolean durable) {
        JobDataMap input = info.getJobDataMap();
        JobDataMap data = input == null ? new JobDataMap() : new JobDataMap(input);
        Class<? extends Job> type = info.getJobClass();
        if (StrUtil.isNotBlank(info.getHandler())) {
            if (type != null || info.getHandler().trim().length() > ScheduleConstants.MAX_HANDLER_LENGTH) {
                throw new IllegalArgumentException("动态任务只能指定处理器名称，长度不超过 "
                        + ScheduleConstants.MAX_HANDLER_LENGTH + " 个字符");
            }
            type = RoutingJob.class;
            ScheduleJobProcessor.MANAGED_JOB_DATA_KEYS.forEach(data::remove);
            data.put(ScheduleConstants.HANDLER, info.getHandler().trim());
            data.put(ScheduleConstants.DISPATCH, info.isDispatch());
            data.put(ScheduleConstants.WORKER_ONLY, info.isWorkerOnly());
        }
        return JobBuilder.newJob(type)
                .withIdentity(key)
                .setJobData(data)
                .storeDurably(durable)
                .build();
    }

    /**
     * 任务是否存在
     *
     * @param jobKey
     * @return
     * @throws SchedulerException
     */
    public boolean checkJobExists(JobKey jobKey) throws SchedulerException {
        return scheduler.checkExists(jobKey);
    }

    /**
     * 触发器是否存在
     *
     * @param triggerKey
     * @return
     * @throws SchedulerException
     */
    public boolean checkTriggerExists(TriggerKey triggerKey) throws SchedulerException {
        return scheduler.checkExists(triggerKey);
    }

    /**
     * 立即开始一个任务
     *
     * @param jobKey
     * @throws SchedulerException
     */
    public void startJobNow(JobKey jobKey) throws SchedulerException {
        this.scheduler.triggerJob(jobKey);
    }

    /**
     * 立即开始一个任务
     *
     * @param name  任务名称，通常是任务定义ID
     * @param group 任务组，通常是业务分组，或者项目分组，或者是服务分组
     * @param map   传递到任务的参数
     * @throws SchedulerException
     */
    public void startJob(String name, String group, JobDataMap map) throws SchedulerException {
        this.scheduler.triggerJob(new JobKey(name, group), map);
    }

    /**
     * 立即开始一个任务
     *
     * @param jobKey 任务key
     * @param map    传递到任务的参数
     * @throws SchedulerException
     */
    public void startJob(JobKey jobKey, JobDataMap map) throws SchedulerException {
        this.scheduler.triggerJob(jobKey, map);
    }

    /**
     * 立即开始一个任务
     *
     * @param name  任务名称，通常是任务定义ID
     * @param group 任务组，通常是业务分组，或者项目分组，或者是服务分组
     * @throws SchedulerException
     */
    public void startJob(String name, String group) throws SchedulerException {
        this.scheduler.triggerJob(new JobKey(name, group));
    }

    /**
     * 删除一个任务
     *
     * @param jobKey
     * @throws SchedulerException
     */
    public void deleteJob(JobKey jobKey) throws SchedulerException {
        this.scheduler.deleteJob(jobKey);
    }

    /**
     * 删除一个任务
     *
     * @param name  任务名称，通常是任务定义ID
     * @param group 任务组，通常是业务分组，或者项目分组，或者是服务分组
     * @throws SchedulerException
     */
    public void deleteJob(String name, String group) throws SchedulerException {
        this.scheduler.deleteJob(new JobKey(name, group));
    }

    /**
     * 暂停一个任务
     *
     * @param name  任务名称，通常是任务定义ID
     * @param group 任务组，通常是业务分组，或者项目分组，或者是服务分组
     * @throws SchedulerException
     */
    public void pauseJob(String name, String group) throws SchedulerException {
        this.scheduler.pauseJob(new JobKey(name, group));
    }

    /**
     * 恢复一个任务
     *
     * @param name  任务名称，通常是任务定义ID
     * @param group 任务组，通常是业务分组，或者项目分组，或者是服务分组
     * @throws SchedulerException
     */
    public void resumeJob(String name, String group) throws SchedulerException {
        this.scheduler.resumeJob(new JobKey(name, group));
    }


    /**
     * 验证cron表达式是否有效
     *
     * @param cronExpression cron表达式
     * @return 是否有效
     */
    public boolean isValidCronExpression(String cronExpression) {
        return ScheduleJobProcessor.isValidCronExpression(cronExpression);
    }


    /**
     * 交由 Quartz 一次删除任务及其所有触发器，避免分步暂停和删除留下部分更新。
     *
     * @param jobName  任务名称
     * @param jobGroup 任务组
     * @return 是否成功移除
     * @throws SchedulerException 调度器异常
     */
    public boolean stopAndRemoveJob(String jobName, String jobGroup) throws SchedulerException {
        return scheduler.deleteJob(JobKey.jobKey(jobName, jobGroup));
    }

    /**
     * 从持久化定义还原任务目标。动态任务仅返回处理器，避免调用方把路由代理误当成业务类。
     * 老的普通类任务继续返回原执行类型。
     *
     * @param detail 已读取的 Quartz 任务
     * @param info 接收执行目标和静态分发配置的查询结果
     */
    private static void readTarget(JobDetail detail, JobInfo info) {
        if (!RoutingJob.class.isAssignableFrom(detail.getJobClass())) {
            info.setJobClass(detail.getJobClass());
            return;
        }
        JobDataMap data = detail.getJobDataMap();
        info.setDispatch(Boolean.TRUE.equals(data.get(ScheduleConstants.DISPATCH)));
        info.setHandler(data.getString(ScheduleConstants.HANDLER));
        info.setWorkerOnly(Boolean.TRUE.equals(data.get(ScheduleConstants.WORKER_ONLY)));
        String type = data.getString(RoutingJob.DELEGATE_CLASS);
        if (StrUtil.isNotBlank(type)) {
            try {
                info.setJobClass(ClassUtils.forName(type, ClassUtils.getDefaultClassLoader()).asSubclass(Job.class));
            } catch (ClassNotFoundException | LinkageError missing) {
                log.warn("调度任务 {} 的原执行类不可用 {}", detail.getKey(), type);
            }
        }
    }

    /**
     * 获取当前正在调度的任务列表
     *
     * @return 任务信息列表
     * @throws SchedulerException 调度器异常
     */
    public List<JobInfo> getRunningJobs() throws SchedulerException {
        List<JobExecutionContext> runningJobs = scheduler.getCurrentlyExecutingJobs();
        return runningJobs.stream().map(context -> {
            JobInfo info = new JobInfo();
            JobKey jobKey = context.getJobDetail().getKey();
            info.setJobName(jobKey.getName());
            info.setJobGroup(jobKey.getGroup());
            readTarget(context.getJobDetail(), info);
            info.setStatus(JobStatus.RUNNING);
            info.setStartDate(context.getFireTime());
            info.setNextState(context.getNextFireTime());
            info.setLastState(context.getPreviousFireTime());

            Trigger trigger = context.getTrigger();
            if (trigger instanceof CronTrigger) {
                info.setCronTab(((CronTrigger) trigger).getCronExpression());
            }
            return info;
        }).collect(Collectors.toList());
    }

    /**
     * 获取所有任务列表（包括暂停的）
     *
     * @return 所有任务信息
     * @throws SchedulerException 调度器异常
     */
    public List<JobInfo> getAllJobs() throws SchedulerException {
        List<JobInfo> jobInfos = new ArrayList<>();

        List<String> jobGroups = scheduler.getJobGroupNames();

        for (String group : jobGroups) {
            Set<JobKey> jobKeys = scheduler.getJobKeys(GroupMatcher.jobGroupEquals(group));

            for (JobKey jobKey : jobKeys) {
                JobDetail jobDetail = null;
                try {
                    jobDetail = scheduler.getJobDetail(jobKey);
                } catch (Exception ignored) {}
                List<? extends Trigger> triggers = scheduler.getTriggersOfJob(jobKey);

                for (Trigger trigger : triggers) {
                    JobInfo info = new JobInfo();
                    info.setJobName(jobKey.getName());
                    info.setJobGroup(jobKey.getGroup());
                    TriggerKey key = trigger.getKey();
                    Trigger.TriggerState triggerState = scheduler.getTriggerState(key);
                    if (null != jobDetail) {
                        readTarget(jobDetail, info);
                    }
                    info.setStatus(getTriggerStatus(triggerState));
                    info.setStartDate(trigger.getStartTime());
                    info.setNextState(trigger.getNextFireTime());
                    info.setLastState(trigger.getPreviousFireTime());
                    info.setTriggerKey(key);
                    if (trigger instanceof CronTrigger) {
                        info.setCronTab(((CronTrigger) trigger).getCronExpression());
                    }
                    jobInfos.add(info);
                }
            }
        }

        return jobInfos;
    }


    /**
     * 关闭调度器
     *
     * @throws SchedulerException 调度器异常
     */
    private void shutdown() throws SchedulerException {
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdown(true);
            log.info(LogUtil.compact("任务调度器已关闭"));
        }
    }


    /**
     * 转换触发器状态为自定义状态枚举
     */
    private static JobStatus getTriggerStatus(Trigger.TriggerState state) {
        switch (state) {
            case NORMAL:
                return JobStatus.NORMAL;
            case PAUSED:
                return JobStatus.PAUSED;
            case COMPLETE:
                return JobStatus.COMPLETE;
            case ERROR:
                return JobStatus.ERROR;
            case BLOCKED:
                return JobStatus.BLOCKED;
            default:
                return JobStatus.UNKNOWN;
        }
    }


    /**
     * 任务状态枚举
     */
    public enum JobStatus {
        NORMAL, PAUSED, RUNNING, COMPLETE, ERROR, BLOCKED, UNKNOWN
    }

    @Override
    public void destroy() throws Exception {
        shutdown();
    }


    /**
     * 热更新 Cron 表达式，固定间隔触发器也可转换为 Cron 触发器。
     * 保留任务数据、未来的开始时间、结束时间、日历限制、优先级与暂停状态。
     *
     * @param triggerName       触发器名称
     * @param triggerGroup      触发器组名
     * @param newCronExpression 新的cron表达式
     * @throws SchedulerException Quartz 无法读取或更新触发器
     */
    public void updateCronTrigger(String triggerName, String triggerGroup, String newCronExpression) throws SchedulerException {
        replaceCronTrigger(TriggerKey.triggerKey(triggerName, triggerGroup), newCronExpression);
    }

    /**
     * 用新的 Cron 更新指定触发器，保留其时间范围、日历、优先级、任务数据和暂停状态。
     *
     * @param triggerKey 现有触发器的完整键
     * @param newCronExpression 有效的 Quartz Cron 表达式
     * @return 触发器存在且已使用该表达式时为真，设置了初始化延时的固定间隔任务拒绝转换
     * @throws SchedulerException Quartz 无法查询或替换触发器
     */
    public boolean replaceCronTrigger(TriggerKey triggerKey, String newCronExpression) throws SchedulerException {
        if (!isValidCronExpression(newCronExpression)) {
            return false;
        }
        Trigger trigger = scheduler.getTrigger(triggerKey);
        if (trigger == null || trigger.getJobDataMap().containsKey(ScheduleConstants.DELAY)) {
            return false;
        }
        TimeZone timeZone = TimeZone.getTimeZone(ScheduleConstants.DEFAULT_TIME_ZONE);
        if (trigger instanceof CronTrigger oldTrigger) {
            if (oldTrigger.getCronExpression().equals(newCronExpression)) {
                return true;
            }
            timeZone = oldTrigger.getTimeZone();
        }
        boolean paused = scheduler.getTriggerState(triggerKey) == Trigger.TriggerState.PAUSED;
        Date now = new Date();
        CronTrigger newTrigger = TriggerBuilder.newTrigger()
                .withIdentity(triggerKey)
                .forJob(trigger.getJobKey())
                .withDescription(trigger.getDescription())
                .startAt(trigger.getStartTime().after(now) ? trigger.getStartTime() : now)
                .endAt(trigger.getEndTime())
                .modifiedByCalendar(trigger.getCalendarName())
                .withPriority(trigger.getPriority())
                .withSchedule(CronScheduleBuilder.cronSchedule(newCronExpression)
                        .withMisfireHandlingInstructionFireAndProceed()
                        .inTimeZone(timeZone)
                )
                .usingJobData(trigger.getJobDataMap())
                .build();

        if (scheduler.rescheduleJob(triggerKey, newTrigger) == null) {
            return false;
        }
        if (paused) {
            scheduler.pauseTrigger(triggerKey);
        }
        return true;
    }
}
