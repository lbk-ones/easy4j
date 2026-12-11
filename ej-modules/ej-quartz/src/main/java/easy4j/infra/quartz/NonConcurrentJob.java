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

import org.quartz.DisallowConcurrentExecution;
import org.quartz.InterruptableJob;
import org.quartz.Job;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.PersistJobDataAfterExecution;
import org.quartz.UnableToInterruptJobException;
import org.quartz.spi.OperableTrigger;
import org.quartz.spi.TriggerFiredBundle;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.scheduling.quartz.SpringBeanJobFactory;
import org.springframework.util.ClassUtils;

/**
 * 为选择串行执行的注解任务提供 Quartz 可持久化的执行类。Quartz 依据 JobKey 在本地或集群内互斥。
 * 每次触发创建一个委托实例，立即重试继续使用该实例。Quartz 工作线程执行任务，调度线程可能请求中断。
 */
@DisallowConcurrentExecution
public class NonConcurrentJob implements InterruptableJob, ApplicationContextAware {
    /**
     * 保存在 JobDetail 中的原执行类名，手动触发和集群节点从 JDBC 恢复时也能读取。
     */
    static final String DELEGATE_CLASS = "easy4jQuartzDelegateClass";

    private ApplicationContext applicationContext;
    private volatile Job delegate;

    /**
     * 接收 Spring 创建当前任务时使用的容器，供委托任务使用同一容器进行注入。
     *
     * @param applicationContext 当前调度器所属的非空 Spring 容器
     */
    @Override
    public void setApplicationContext(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /**
     * 按当前触发信息创建并执行原任务，将执行结果和任务数据留在 Quartz 提供的上下文中。
     *
     * @param context Quartz 本次触发的非空上下文
     * @throws JobExecutionException 原任务无法创建或执行失败
     */
    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        if (delegate == null) {
            JobDetail detail = context.getJobDetail();
            String className = detail.getJobDataMap().getString(DELEGATE_CLASS);
            try {
                Class<? extends Job> jobClass = ClassUtils.forName(className, ClassUtils.getDefaultClassLoader())
                        .asSubclass(Job.class);
                JobDetail delegateDetail = detail.getJobBuilder().ofType(jobClass).build();
                TriggerFiredBundle bundle = new TriggerFiredBundle(
                        delegateDetail,
                        (OperableTrigger) context.getTrigger(),
                        context.getCalendar(),
                        context.isRecovering(),
                        context.getFireTime(),
                        context.getScheduledFireTime(),
                        context.getPreviousFireTime(),
                        context.getNextFireTime()
                );
                /*
                 * 复用 Spring 的任务工厂，保留注入与任务参数绑定。将原上下文交给业务任务，
                 * Quartz 才能继续保存业务任务写入的状态并处理重试。
                 */
                SpringBeanJobFactory factory = new SpringBeanJobFactory();
                if (applicationContext != null) {
                    factory.setApplicationContext(applicationContext);
                }
                factory.setSchedulerContext(context.getScheduler().getContext());
                delegate = factory.newJob(bundle, context.getScheduler());
            } catch (Exception e) {
                throw new JobExecutionException("无法创建 Quartz 任务 " + detail.getKey() + " 的执行类 " + className, e);
            }
        }
        delegate.execute(context);
    }

    /**
     * 将 Quartz 的本机中断请求转给支持中断的委托任务。
     *
     * @throws UnableToInterruptJobException 委托任务尚未创建、未实现中断或拒绝中断
     */
    @Override
    public void interrupt() throws UnableToInterruptJobException {
        if (delegate instanceof InterruptableJob interruptableJob) {
            interruptableJob.interrupt();
        } else {
            throw new UnableToInterruptJobException("当前 Quartz 任务未提供可中断的执行实例");
        }
    }

    /**
     * 判断当前串行任务是否已建立支持中断的委托，供控制台显示可用操作。
     *
     * @return 委托任务已经建立并实现 Quartz 中断入口时返回 true
     */
    boolean hasInterruptibleDelegate() {
        return delegate instanceof InterruptableJob;
    }

    /**
     * 用于原类带有状态保存注解的串行任务。Quartz 在触发完成后保存任务数据，并沿用父类的互斥规则。
     */
    @PersistJobDataAfterExecution
    public static class Persisting extends NonConcurrentJob {
    }
}
