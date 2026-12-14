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

import easy4j.infra.quartz.QuartzJobProcessor.RegisteredJob;
import io.github.lbkones.pure.crypto.DigestUtil;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.context.api.lock.DbLock;
import lombok.extern.slf4j.Slf4j;
import org.quartz.*;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * job 任务启动
 * 并重新更新 注解类型任务
 *
 * @author bokun.li
 * @date 2025-09-17
 */
@Slf4j
public class QuartzJobStart implements ApplicationContextAware, ApplicationListener<ContextRefreshedEvent> {

    boolean isInit = false;
    Scheduler scheduler;
    ApplicationContext applicationContext;
    Easy4jQzScheduler easy4jQuartzScheduler;

    public QuartzJobStart(Scheduler scheduler, Easy4jQzScheduler easy4jQuartzScheduler2) {
        this.scheduler = scheduler;
        this.easy4jQuartzScheduler = easy4jQuartzScheduler2;
    }

    public static String getDefaultSysQuartzGroupName() {
        String serverName = Easy4j.getProperty(SysConstant.EASY4J_SERVER_NAME);
        return serverName + "AnnotationQuartzJobGroup";
    }


    @Override
    public void setApplicationContext(ApplicationContext applicationContext2) throws BeansException {
        this.applicationContext = applicationContext2;
    }


    /**
     * 在所属根容器刷新时同步任务，并启动或恢复本节点调度器。
     * JDBC 集群中由持有启动锁的节点刷新共享定义，其他节点使用已注册的定义启动。
     *
     * @param event 包含已初始化的 Spring 容器
     * @throws IllegalStateException Quartz 无法同步任务或启动
     */
    @Override
    public synchronized void onApplicationEvent(ContextRefreshedEvent event) {
        ApplicationContext context = event.getApplicationContext();
        if (isInit || context != applicationContext || context.getParent() != null || scheduler == null
                || Config.isJdbcSchedulingDisabled(context.getEnvironment())) {
            return;
        }
        try {
            if (scheduler.isShutdown()) {
                return;
            }
            if (scheduler.getMetaData().isJobStoreClustered()) {
                String lockKey = DigestUtil.md5Hex("easy4j-quartz-start-init-override-lock");
                DbLock lock = acquireRefreshLock(lockKey);
                if (lock != null) {
                    try {
                        refreshRegisteredJobs(context);
                    } finally {
                        lock.unLock(lockKey);
                    }
                }
            } else {
                refreshRegisteredJobs(context);
            }
            easy4jQuartzScheduler.start();
            isInit = true;
        } catch (SchedulerException e) {
            throw new IllegalStateException("Quartz 任务初始化或启动失败", e);
        }
    }

    /**
     * 尝试获取共享任务的启动锁。锁被其他节点持有或锁服务不可用时，跳过本节点的定义刷新。
     *
     * @param lockKey 存入数据库的定长锁标识
     * @return 已取得的数据库锁，调用方负责释放，未取得时返回 null
     */
    private DbLock acquireRefreshLock(String lockKey) {
        try {
            DbLock lock = Easy4j.getContext().get(DbLock.class);
            lock.lock(lockKey, 2, "注解任务初始化上锁");
            return lock;
        } catch (RuntimeException e) {
            log.warn("未获取 Quartz 初始化锁，本节点沿用已注册的任务定义", e);
            return null;
        }
    }

    /**
     * 统一刷新类任务和方法任务，使用 Spring 已解析的触发器保留占位符和配置中心的覆盖结果。
     * 正在运行的调度器在更新期间暂停获取触发器，更新完成后由启动入口恢复。
     *
     * @param context 当前调度器所属的根容器
     * @throws SchedulerException Quartz 无法读写任务或触发器
     */
    private void refreshRegisteredJobs(ApplicationContext context) throws SchedulerException {
        Collection<RegisteredJob> jobs = context.getBeansOfType(RegisteredJob.class).values();
        var activeKeys = new HashSet<TriggerKey>();
        scheduler.standby();
        for (RegisteredJob job : jobs) {
            Trigger desired = context.getBean(job.triggerBeanName(), Trigger.class);
            activeKeys.add(desired.getKey());
            if (!job.annotation().restartRefresh()) {
                continue;
            }
            JobDetail detail = context.getBean(job.jobBeanName(), JobDetail.class);
            refreshJobConcurrency(scheduler, detail);
            Trigger current = scheduler.getTrigger(desired.getKey());
            if (current == null) {
                scheduler.scheduleJob(desired);
            } else if (!sameSchedule(current, desired)) {
                boolean paused = scheduler.getTriggerState(desired.getKey()) == Trigger.TriggerState.PAUSED;
                scheduler.rescheduleJob(desired.getKey(), desired);
                if (paused) {
                    scheduler.pauseTrigger(desired.getKey());
                }
            }
        }
        if (!jobs.isEmpty() && Boolean.TRUE.equals(Easy4j.getEnvProperty(
                SysConstant.EASY4J_QUARTZ_JOB_RESTART_CHECK_DELETE, Boolean.class, context.getEnvironment()))) {
            removeStaleTriggers(activeKeys);
        }
    }

    /**
     * 比较本模块管理的调度规则。忽略上次触发时间等执行状态，配置相同时保留该状态。
     *
     * @param current 调度器当前的触发器
     * @param desired 本次加载配置生成的触发器
     * @return 两者的调度规则和任务数据相同时返回 true
     */
    private static boolean sameSchedule(Trigger current, Trigger desired) {
        if (!Objects.equals(current.getDescription(), desired.getDescription())
                || current.getMisfireInstruction() != desired.getMisfireInstruction()
                || !current.getJobDataMap().equals(desired.getJobDataMap())) {
            return false;
        }
        if (current instanceof CronTrigger oldCron && desired instanceof CronTrigger newCron) {
            return oldCron.getCronExpression().equals(newCron.getCronExpression())
                    && oldCron.getTimeZone().getID().equals(newCron.getTimeZone().getID());
        }
        return current instanceof SimpleTrigger oldSimple && desired instanceof SimpleTrigger newSimple
                && oldSimple.getRepeatInterval() == newSimple.getRepeatInterval()
                && oldSimple.getRepeatCount() == newSimple.getRepeatCount();
    }

    /**
     * 清理登记中已移除的注解触发器，只有任务没有其他触发器时才删除任务本身。
     *
     * @param activeKeys 当前容器注册的注解触发器键，包含禁用重启刷新的任务
     * @throws SchedulerException Quartz 无法检查或删除持久化触发器
     */
    private void removeStaleTriggers(Set<TriggerKey> activeKeys) throws SchedulerException {
        for (TriggerKey key : scheduler.getTriggerKeys(GroupMatcher.anyTriggerGroup())) {
            if (activeKeys.contains(key)) {
                continue;
            }
            Trigger trigger = scheduler.getTrigger(key);
            if (trigger == null || !trigger.getJobDataMap().containsKey(QzConstant.QUARTZ_JOB_CLASS)) {
                continue;
            }
            JobKey jobKey = trigger.getJobKey();
            if (!key.equals(TriggerKey.triggerKey(QuartzJobProcessor.getTriggerName(jobKey.getName()), jobKey.getGroup()))) {
                continue;
            }
            if (scheduler.unscheduleJob(key) && scheduler.getTriggersOfJob(jobKey).isEmpty()) {
                scheduler.deleteJob(jobKey);
            }
        }
    }

    /**
     * 同步已有任务的执行类、方法路由和日志配置，保留应用存储在任务中的其他数据及恢复设置。
     *
     * @param scheduler 管理当前任务的 Quartz 调度器
     * @param desired 根据当前注解生成的持久任务定义
     * @throws SchedulerException Quartz 无法读取或更新持久任务
     */
    static void refreshJobConcurrency(Scheduler scheduler, JobDetail desired) throws SchedulerException {
        JobDetail existing = scheduler.getJobDetail(desired.getKey());
        if (existing == null) {
            scheduler.addJob(desired, false);
            return;
        }
        JobDataMap data = new JobDataMap(existing.getJobDataMap());
        for (String key : QuartzJobProcessor.MANAGED_JOB_DATA_KEYS) {
            if (desired.getJobDataMap().containsKey(key)) {
                data.put(key, desired.getJobDataMap().get(key));
            } else if (key.equals(NonConcurrentJob.DELEGATE_CLASS)
                    || existing.getJobDataMap().containsKey(QzConstant.QUARTZ_JOB_CLASS_METHOD)) {
                data.remove(key);
            }
        }
        if (existing.getJobClass() == desired.getJobClass() && existing.getJobDataMap().equals(data)) {
            return;
        }
        scheduler.addJob(existing.getJobBuilder()
                .ofType(desired.getJobClass())
                .setJobData(data)
                .build(), true, true);
    }
}
