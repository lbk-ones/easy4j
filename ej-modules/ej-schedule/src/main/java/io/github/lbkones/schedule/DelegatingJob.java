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

import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.quartz.JobDataMap;
import org.quartz.InterruptableJob;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.UnableToInterruptJobException;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.util.ClassUtils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * 在 Quartz 工作线程中调用注解方法。优先使用当前容器中的业务 Bean，普通类由代理创建实例。
 * 业务方法自身负责其共享状态的线程安全。
 */
public class DelegatingJob extends AbstractEasy4jJob implements ApplicationContextAware, InterruptableJob {
    private ApplicationContext applicationContext;
    private final Object executionMonitor = new Object();
    private Thread worker;
    private boolean cancellationRequested;

    /**
     * 保存创建当前代理的容器，防止多个调度器调用到其他容器的业务 Bean。
     *
     * @param applicationContext 创建当前任务的 Spring 容器
     */
    @Override
    public void setApplicationContext(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /**
     * 调用已登记的方法，并将调用异常交还 Quartz。优先使用任务定义中的路由，
     * 独立构建的周期触发器也可通过自身的调度字段指定目标方法。
     *
     * @param context 本次触发的 Quartz 上下文
     * @throws JobExecutionException 方法元数据缺失、无法调用或业务方法执行失败
     */
    @Override
    public void executeJob(JobExecutionContext context) throws JobExecutionException {
        JobDataMap detail = context.getJobDetail().getJobDataMap();
        JobDataMap route = detail.containsKey(ScheduleConstants.JOB_CLASS_METHOD)
                ? detail : context.getTrigger().getJobDataMap();
        String className = route.getString(ScheduleConstants.JOB_CLASS);
        String methodName = route.getString(ScheduleConstants.JOB_CLASS_METHOD);
        if (StrUtil.isBlank(className) || StrUtil.isBlank(methodName)) {
            throw new JobExecutionException("Quartz 方法任务缺少调用目标 " + context.getJobDetail().getKey());
        }

        try {
            Class<?> type = ClassUtils.forName(className, ClassUtils.getDefaultClassLoader());
            Method method = type.getDeclaredMethod(methodName, JobExecutionContext.class);
            Object target = Modifier.isStatic(method.getModifiers()) ? null : getInstance(type);
            if (target != null) {
                method = AopUtils.selectInvocableMethod(method, target.getClass());
            }
            Method invocation = ReflectUtil.setAccessible(method);
            synchronized (executionMonitor) {
                if (cancellationRequested) {
                    return;
                }
                worker = Thread.currentThread();
            }
            try {
                invocation.invoke(target, context);
            } finally {
                synchronized (executionMonitor) {
                    worker = null;
                    if (cancellationRequested) {
                        /*
                         * 仅清理本任务发出的中断，避免它泄漏到 Quartz 复用线程上的下一项任务。
                         */
                        Thread.interrupted();
                    }
                }
            }
        } catch (InvocationTargetException e) {
            Throwable cause = e.getTargetException();
            if (cause instanceof JobExecutionException quartzFailure) {
                throw quartzFailure;
            }
            throw new JobExecutionException("Quartz 方法任务执行失败 " + className + SP.HASH + methodName, cause);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new JobExecutionException("无法调用 Quartz 方法任务 " + className + SP.HASH + methodName, e);
        }
    }

    /**
     * 记录取消请求，并向正在调用业务方法的工作线程发送协作式中断。
     * 业务方法需要响应中断。尚未进入业务方法的执行将跳过调用。
     *
     * @throws UnableToInterruptJobException JVM 拒绝中断工作线程时抛出
     */
    @Override
    public void interrupt() throws UnableToInterruptJobException {
        synchronized (executionMonitor) {
            if (worker != null) {
                try {
                    worker.interrupt();
                } catch (SecurityException e) {
                    throw new UnableToInterruptJobException(e);
                }
            }
            cancellationRequested = true;
        }
    }

    /**
     * 查找可用的 Spring Bean。当前容器中没有此类型时，沿用普通类的无参实例化方式。
     *
     * @param type 声明任务方法的类型
     * @return 接收本次调用的目标对象
     */
    private Object getInstance(Class<?> type) {
        ApplicationContext context = applicationContext == null ? SpringUtil.getApplicationContext() : applicationContext;
        Object bean = context == null ? null : context.getBeanProvider(type).getIfAvailable();
        return bean == null ? ReflectUtil.newInstance(type) : bean;
    }
}
