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
package io.github.lbkones.log;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronTrigger;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.TimeZone;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 注册数据库请求日志及清理任务。无 Spring JDBC 的应用保留日志注解，
 * 不创建写库切面和后台清理线程。
 *
 * @author bokun.li
 * @date 2025-06-08 18:45:45
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(JdbcOperations.class)
public class Config implements AutoRegisterContext {

    /**
     * 关闭自动建表时请求日志整体跳过，不创建批量写入队列及其工作线程。
     *
     * @return 随应用关闭的批量写入器
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = SysConstant.DISABLED_DB_AUTO_DDL, havingValue = "false", matchIfMissing = true)
    public RequestLogBatchWriter requestLogBatchWriter() {
        return new RequestLogBatchWriter();
    }

    /**
     * 仅在允许处理请求日志时创建用于提交请求结果的执行器。
     *
     * @return 由 Spring 容器关闭的请求日志执行器
     */
    @Bean
    @ConditionalOnProperty(name = SysConstant.DISABLED_DB_AUTO_DDL, havingValue = "false", matchIfMissing = true)
    public ThreadPoolTaskExecutor requestLogExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        EjLogProperties.Executor properties = EjLogProperties.current().getExecutor();
        int coreSize = Math.max(1, properties.getCoreSize());
        int maxSize = Math.max(coreSize, properties.getMaxSize());
        int queueSize = Math.max(1, properties.getQueueSize());
        executor.setCorePoolSize(coreSize);
        executor.setMaxPoolSize(maxSize);
        executor.setQueueCapacity(queueSize);
        executor.setThreadNamePrefix("easy4j-request-log-");
        executor.setThreadFactory(Easy4jThreads.threadFactory(executor.getThreadNamePrefix(), executor));
        // 队列满时显式拒绝，避免数据库故障拖慢业务请求线程。
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }

    /**
     * 仅在允许维护日志表时创建单线程调度器，容器关闭时一并释放。
     *
     * @return 请求日志清理专用的调度器
     */
    @Bean
    @ConditionalOnProperty(name = SysConstant.DISABLED_DB_AUTO_DDL, havingValue = "false", matchIfMissing = true)
    public ThreadPoolTaskScheduler requestLogCleanupScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("easy4j-log-cleanup-");
        scheduler.setThreadFactory(Easy4jThreads.threadFactory(scheduler.getThreadNamePrefix(), scheduler));
        return scheduler;
    }

    /**
     * 在单例就绪后按应用的清理策略注册任务，禁用自动建表时不登记清理回调。
     *
     * @param requestLogCleanupScheduler 容器管理的日志清理调度器
     * @return 负责登记定时任务的单例回调
     */
    @Bean
    @ConditionalOnProperty(name = SysConstant.DISABLED_DB_AUTO_DDL, havingValue = "false", matchIfMissing = true)
    public SmartInitializingSingleton requestLogCleanupRegistration(
            @Qualifier("requestLogCleanupScheduler") ThreadPoolTaskScheduler requestLogCleanupScheduler) {
        return () -> {
            EjLogProperties.Cleanup cleanup = EjLogProperties.current().getCleanup();
            if (!cleanup.isEnabled()) {
                return;
            }
            String cron = cleanup.getCron();
            String zoneName = cleanup.getZone();
            ZoneId zone = ZoneId.of(zoneName);
            requestLogCleanupScheduler.schedule(() -> {
                int days = Math.max(1, EjLogProperties.current().getCleanup().getRetentionDays());
                /*
                 * 使用自然日作为边界，避免清理仍在保留期内的数据。
                 */
                Date cutoff = Date.from(LocalDate.now(zone).minusDays(days).atStartOfDay(zone).toInstant().minusMillis(1));
                DbLog.getDbLog().clearLog(cutoff);
            }, new CronTrigger(cron, TimeZone.getTimeZone(zone)));
        };
    }

    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        easy4jContext.register(DbLog.getDbLog());
    }
}
