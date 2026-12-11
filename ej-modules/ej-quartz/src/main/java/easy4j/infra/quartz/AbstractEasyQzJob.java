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

import easy4j.infra.actuator.MetricsBuilder;
import easy4j.infra.actuator.MetricsFactory;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.github.lbkones.pure.text.StrUtil;
import org.quartz.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.quartz.QuartzJobBean;

import java.util.concurrent.TimeUnit;

/**
 * job继承父类
 * 会自动统计指标
 * 打印执行时间和执行信息
 *
 * @author bokun.li
 * @date 2025/9/18
 */
public abstract class AbstractEasyQzJob extends QuartzJobBean implements Job {

    private final Logger log = LoggerFactory.getLogger(this.getClass());

    public abstract void executeJob(JobExecutionContext context) throws JobExecutionException;

    /**
     * 执行任务并记录计数和耗时。任务抛出的 Quartz 异常保留立即重试和取消触发等指令。
     *
     * @param context 本次触发的 Quartz 上下文
     * @throws JobExecutionException 任务执行失败或请求 Quartz 调整后续触发
     */
    @Override
    protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        long beginTime = System.currentTimeMillis();
        Counter errorCounter = null;
        Timer timer = null;
        boolean printLog = false;
        try {
            JobDataMap mergedJobDataMap = context.getMergedJobDataMap();
            printLog = !mergedJobDataMap.containsKey(QzConstant.PRINT_LOG) || mergedJobDataMap.getBoolean(QzConstant.PRINT_LOG);

            Boolean property = Easy4j.getProperty(SysConstant.EASY4J_IS_GLOBAL_PRINT_LOG, boolean.class);
            if (Boolean.FALSE.equals(property)) printLog = false;
            String metricCountName = StrUtil.blankToDefault(mergedJobDataMap.getString(QzConstant.METRIC_COUNT_NAME), QzConstant.DEFAULT_METRIC_QUARTZ_COUNT_NAME);
            String metricTimeName = StrUtil.blankToDefault(mergedJobDataMap.getString(QzConstant.METRIC_TIME_NAME), QzConstant.DEFAULT_METRIC_QUARTZ_TIME_NAME);
            String metricCountDesc = mergedJobDataMap.getString(QzConstant.METRIC_COUNT_DESC);
            String metricTimeDesc = mergedJobDataMap.getString(QzConstant.METRIC_TIME_DESC);
            MetricsBuilder instance = MetricsFactory.getInstance();
            Counter counter = instance.buildCounter(metricCountName, metricCountDesc, null);
            errorCounter = instance.buildCounter(QzConstant.DEFAULT_METRIC_QUARTZ_EXCEPTION_COUNT_NAME, "quartz exe error count", null);
            counter.increment();
            JobDetail jobDetail = context.getJobDetail();
            JobKey key = jobDetail.getKey();
            if (printLog) {
                log.info("begin execute job....{},{}", key.getName(), key.getGroup());
            }
            timer = instance.buildTimer(metricTimeName, metricTimeDesc, null);

            executeJob(context);
        } catch (Throwable e) {
            if (null != errorCounter) {
                errorCounter.increment();
            }
            if (e instanceof JobExecutionException quartzFailure) {
                throw quartzFailure;
            }
            throw new JobExecutionException(e.getMessage(), e, false);
        } finally {
            long l = System.currentTimeMillis() - beginTime;
            if (timer != null) {
                timer.record(l, TimeUnit.MILLISECONDS);
            }
            if (printLog) {
                log.info("end job,cost time....{}ms", l);
            }
        }
    }
}
