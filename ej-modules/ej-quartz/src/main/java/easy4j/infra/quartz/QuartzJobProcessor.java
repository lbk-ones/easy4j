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

import io.github.lbkones.pure.collection.Pair;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;
import org.quartz.JobDataMap;

import io.github.lbkones.pure.spring.SpringUtil;
import  io.github.lbkones.config.api.ConfigCenterFactory;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.context.api.lock.DbLock;
import freemarker.template.utility.DateUtil;
import freemarker.template.utility.UnrecognizedTimeZoneException;
import lombok.extern.slf4j.Slf4j;
import org.quartz.*;
import org.springframework.beans.factory.BeanDefinitionStoreException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionReaderUtils;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 扫描并注册注解任务。启动刷新通过当前容器的登记信息取得已解析的任务明细和触发器。
 */
@Slf4j
public class QuartzJobProcessor implements ImportBeanDefinitionRegistrar, EnvironmentAware {

    public static final String TRIGGER_SUFFIX = "ATiger";
    private static final String REGISTRATION_ATTRIBUTE = RegisteredJob.class.getName();
    /**
     * 重启刷新时由框架同步的任务数据键，业务任务的其他数据由 Quartz 保留。
     */
    static final List<String> MANAGED_JOB_DATA_KEYS = List.of(
            NonConcurrentJob.DELEGATE_CLASS, QzConstant.QUARTZ_JOB_CLASS, QzConstant.QUARTZ_JOB_CLASS_METHOD,
            QzConstant.PRINT_LOG, QzConstant.METRIC_COUNT_NAME, QzConstant.METRIC_TIME_NAME,
            QzConstant.METRIC_COUNT_DESC, QzConstant.METRIC_TIME_DESC
    );

    /**
     * 最近一次扫描结果的只读快照，供已有静态调用方读取。
     */
    @Getter
    private static volatile List<Pair<Class<?>, Method>> methodJobList = List.of();

    /**
     * 最近一次扫描结果的只读快照，实际启动逻辑使用容器内登记。
     */
    @Getter
    private static volatile List<JobInfo> allJobInfo = List.of();

    private Environment environment;

    /**
     * 扫描指定包及子包。未显式指定包时扫描启用类所在包，重叠扫描只登记一次。
     *
     * @param importingClassMetadata 声明启用注解的配置类元数据
     * @param registry 当前容器的 Bean 定义注册器
     * @throws BeanDefinitionStoreException 无法扫描任务或不同声明使用了同一个任务键
     */
    @Override
    public void registerBeanDefinitions(AnnotationMetadata importingClassMetadata, BeanDefinitionRegistry registry) {
        Map<String, Object> attributes = importingClassMetadata.getAnnotationAttributes(EnableEasy4jQzJobs.class.getName());
        if (attributes == null || Config.isJdbcSchedulingDisabled(environment)) {
            return;
        }
        String[] basePackages = (String[]) attributes.get("basePackages");
        if (basePackages.length == 0) {
            basePackages = new String[]{ClassUtils.getPackageName(importingClassMetadata.getClassName())};
        }
        for (String basePackage : basePackages) {
            if (StrUtil.isNotBlank(basePackage)) {
                scanAndRegisterJobs(basePackage, registry);
                registerMethod(basePackage, registry);
            }
        }

        var methods = new ArrayList<Pair<Class<?>, Method>>();
        var jobs = new ArrayList<JobInfo>();
        for (String beanName : registry.getBeanDefinitionNames()) {
            if (registry.getBeanDefinition(beanName).getAttribute(REGISTRATION_ATTRIBUTE) instanceof RegisteredJob job) {
                if (job.method() != null) {
                    methods.add(new Pair<>(job.targetClass(), job.method()));
                }
                JobKey key = job.key();
                jobs.add(new JobInfo().setJobName(key.getName()).setJobGroup(key.getGroup())
                        .setTriggerKey(TriggerKey.triggerKey(getTriggerName(key.getName()), key.getGroup())));
            }
        }
        methodJobList = List.copyOf(methods);
        allJobInfo = List.copyOf(jobs);
    }

    /**
     * 取得注解任务的触发器名称。
     *
     * @param prefixName Quartz 任务名
     * @return 沿用持久化格式的触发器名
     */
    public static String getTriggerName(String prefixName) {
        return prefixName + TRIGGER_SUFFIX;
    }

    /**
     * 根据字节码注解筛选方法任务，单个签名不匹配的方法只影响自身。
     *
     * @param basePackage 搜索的包及其子包
     * @param registry 当前容器的 Bean 定义注册器
     * @throws BeanDefinitionStoreException 无法读取已声明任务的类型
     */
    private void registerMethod(String basePackage, BeanDefinitionRegistry registry) {
        var resolver = new PathMatchingResourcePatternResolver();
        var readers = new CachingMetadataReaderFactory(resolver);
        String annotationName = Easy4jQzJob.class.getName();
        try {
            String pattern = "classpath*:" + ClassUtils.convertClassNameToResourcePath(basePackage) + "/**/*.class";
            for (Resource resource : resolver.getResources(pattern)) {
                AnnotationMetadata metadata = readers.getMetadataReader(resource).getAnnotationMetadata();
                if (metadata.hasAnnotation(annotationName) || !metadata.hasAnnotatedMethods(annotationName)) {
                    continue;
                }
                Class<?> type = ClassUtils.forName(metadata.getClassName(), resolver.getClassLoader());
                for (Method method : type.getDeclaredMethods()) {
                    Easy4jQzJob annotation = method.getAnnotation(Easy4jQzJob.class);
                    if (annotation == null || method.isBridge() || method.isSynthetic()) {
                        continue;
                    }
                    if (method.getParameterCount() != 1 || method.getParameterTypes()[0] != JobExecutionContext.class) {
                        log.warn("跳过 Quartz 方法任务 {}，方法需要一个 JobExecutionContext 参数", method);
                        continue;
                    }
                    if (StrUtil.isBlank(annotation.name())
                            || (StrUtil.isBlank(annotation.cron()) && annotation.fixedRate() == -1)) {
                        log.warn("跳过 Quartz 方法任务 {}，需要填写任务名称和调度规则", method);
                        continue;
                    }
                    registerJobAndTrigger(DelegatingJob.class, type, getMethodJobName(method, type, annotation),
                            annotation, registry, method);
                }
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new BeanDefinitionStoreException("无法扫描 Quartz 方法任务，包名为 " + basePackage, e);
        }
    }

    /**
     * 按兼容格式生成方法任务名称。
     *
     * @param method 被调度的方法
     * @param clazz 方法所属类型
     * @param annotation 提供名称后缀的注解
     * @return 用于构造 JobKey 的任务名称
     */
    @NotNull
    public static String getMethodJobName(Method method, Class<?> clazz, Easy4jQzJob annotation) {
        return clazz.getSimpleName() + SP.UNDERSCORE + method.getName() + annotation.name();
    }

    /**
     * 注册类任务。类型未实现 Job 时记录原因并继续扫描。
     *
     * @param basePackage 搜索的包及其子包
     * @param registry 当前容器的 Bean 定义注册器
     * @throws BeanDefinitionStoreException 无法加载已声明的任务类型
     */
    private void scanAndRegisterJobs(String basePackage, BeanDefinitionRegistry registry) {
        for (BeanDefinition candidate : QuartzJobScanner.scan(basePackage)) {
            String className = candidate.getBeanClassName();
            if (StrUtil.isBlank(className)) {
                continue;
            }
            try {
                Class<?> type = ClassUtils.forName(className, ClassUtils.getDefaultClassLoader());
                if (!Job.class.isAssignableFrom(type)) {
                    log.warn("跳过 Quartz 类任务 {}，类型需要实现 org.quartz.Job", className);
                    continue;
                }
                Class<? extends Job> jobClass = type.asSubclass(Job.class);
                Easy4jQzJob annotation = jobClass.getAnnotation(Easy4jQzJob.class);
                if (annotation != null) {
                    registerJobAndTrigger(jobClass, jobClass, getJobName(jobClass, annotation), annotation, registry, null);
                }
            } catch (ClassNotFoundException e) {
                throw new BeanDefinitionStoreException("无法加载 Quartz 类任务 " + className, e);
            }
        }
    }

    /**
     * 读取类任务名称，名称缺省时使用类的简单名称。
     *
     * @param jobClass 类任务类型
     * @param quartzJob 任务注解
     * @return 用于构造 JobKey 的任务名称
     */
    public static String getJobName(Class<? extends Job> jobClass, Easy4jQzJob quartzJob) {
        return StrUtil.isNotBlank(quartzJob.name()) ? quartzJob.name() : jobClass.getSimpleName();
    }

    /**
     * 注册任务明细、触发器和容器内登记。Quartz 按任务名与分组区分任务，Spring Bean 名冲突时追加序号。
     *
     * @param jobClass Quartz 执行的任务类或方法代理类
     * @param targetClass 声明任务注解的应用类型
     * @param jobName 已解析的实际任务名
     * @param quartzJob 任务注解
     * @param registry 当前容器的 Bean 定义注册器
     * @param method 目标方法，类任务时为 null
     * @throws BeanDefinitionStoreException 同一 Quartz 任务键对应不同声明
     */
    private void registerJobAndTrigger(Class<? extends Job> jobClass, Class<?> targetClass, String jobName,
                                       Easy4jQzJob quartzJob, BeanDefinitionRegistry registry, Method method) {
        JobKey key = JobKey.jobKey(jobName, quartzJob.group());
        String registrationName = REGISTRATION_ATTRIBUTE + "." + key.getGroup().length() + "." + key.getGroup() + jobName;
        if (registry.containsBeanDefinition(registrationName)) {
            Object value = registry.getBeanDefinition(registrationName).getAttribute(REGISTRATION_ATTRIBUTE);
            if (value instanceof RegisteredJob existing && existing.targetClass() == targetClass
                    && Objects.equals(existing.method(), method)) {
                return;
            }
            throw new BeanDefinitionStoreException("重复的 Quartz 任务键 " + key + "，当前声明 "
                    + targetClass.getName() + "，已有声明 " + value);
        }

        String jobBeanName = availableBeanName(jobName + "JobDetail", registry);
        BeanDefinition jobDefinition = BeanDefinitionBuilder.genericBeanDefinition(JobDetail.class, () -> {
            JobDetail detail = getJobDetail(jobClass, quartzJob, jobName);
            if (method != null) {
                /*
                 * 手动触发由 Quartz 创建临时触发器，需要从任务明细读取目标方法。
                 */
                detail.getJobDataMap().put(QzConstant.QUARTZ_JOB_CLASS, targetClass.getName());
                detail.getJobDataMap().put(QzConstant.QUARTZ_JOB_CLASS_METHOD, method.getName());
                detail.getJobDataMap().put(QzConstant.PRINT_LOG, quartzJob.printLog());
                detail.getJobDataMap().put(QzConstant.METRIC_COUNT_NAME, quartzJob.metricCountName());
                detail.getJobDataMap().put(QzConstant.METRIC_TIME_NAME, quartzJob.metricTimeName());
                detail.getJobDataMap().put(QzConstant.METRIC_COUNT_DESC, quartzJob.metricCountDesc());
                detail.getJobDataMap().put(QzConstant.METRIC_TIME_DESC, quartzJob.metricTimeDesc());
            }
            return detail;
        }).getBeanDefinition();
        registry.registerBeanDefinition(jobBeanName, jobDefinition);

        String triggerName = getTriggerName(jobName);
        String triggerBeanName = availableBeanName(triggerName, registry);
        String cron = StrUtil.blankToDefault(cronHotReload(key.getGroup(), jobName, triggerName, registry), quartzJob.cron());
        BeanDefinition triggerDefinition = BeanDefinitionBuilder.genericBeanDefinition(Trigger.class,
                () -> getTrigger(jobClass, jobName, quartzJob, cron, environment::resolvePlaceholders, method, targetClass))
                .getBeanDefinition();
        triggerDefinition.setDependsOn(jobBeanName);
        registry.registerBeanDefinition(triggerBeanName, triggerDefinition);

        if (method == null && Arrays.stream(registry.getBeanDefinitionNames())
                .map(registry::getBeanDefinition)
                .noneMatch(definition -> targetClass.getName().equals(definition.getBeanClassName()))) {
            String classBeanName = availableBeanName(
                    "easy4jQuartzBean" + StrUtil.upperFirst(targetClass.getSimpleName()), registry);
            registry.registerBeanDefinition(classBeanName,
                    BeanDefinitionBuilder.genericBeanDefinition(targetClass).setLazyInit(true).getBeanDefinition());
        }

        RegisteredJob registration = new RegisteredJob(key, targetClass, method, quartzJob, jobBeanName, triggerBeanName);
        BeanDefinition definition = BeanDefinitionBuilder.genericBeanDefinition(RegisteredJob.class, () -> registration)
                .getBeanDefinition();
        definition.setAttribute(REGISTRATION_ATTRIBUTE, registration);
        registry.registerBeanDefinition(registrationName, definition);
    }

    /**
     * 保留已有的 Bean 命名约定，仅在 Bean 名已被占用时为新定义分配后缀。
     *
     * @param preferred 原命名规则生成的首选 Bean 名
     * @param registry 当前容器的 Bean 定义注册器
     * @return 尚未被占用的 Bean 名
     */
    private static String availableBeanName(String preferred, BeanDefinitionRegistry registry) {
        return registry.isBeanNameInUse(preferred) ? BeanDefinitionReaderUtils.uniqueBeanName(preferred, registry) : preferred;
    }

    /**
     * 当前容器登记的任务及其 Bean 名称，启动刷新直接读取已解析的任务定义。
     *
     * @param key Quartz 任务键
     * @param targetClass 声明任务的应用类型
     * @param method 目标方法，类任务时为空
     * @param annotation 任务注解
     * @param jobBeanName 任务明细 Bean 名
     * @param triggerBeanName 触发器 Bean 名
     */
    record RegisteredJob(JobKey key, Class<?> targetClass, Method method, Easy4jQzJob annotation,
                         String jobBeanName, String triggerBeanName) {
    }

    /**
     * 构建注解任务的持久化定义。需要串行的任务使用 Quartz 能从 JDBC 重新识别的执行类，
     * 并把原执行类写入任务数据。任务类原有的 Quartz 并发和状态保存规则继续生效。
     *
     * @param jobClass 运行类任务的 Quartz Job 类，或运行方法任务的代理类
     * @param quartzJob 定义任务标识、描述和并发策略的注解
     * @param jobName 已解析的任务名称，和注解中的组名共同标识任务
     * @return 用于注册到 Quartz 的持久任务定义
     */
    public static JobDetail getJobDetail(Class<? extends Job> jobClass, Easy4jQzJob quartzJob, String jobName) {
        JobDetail detail = JobBuilder.newJob(jobClass)
                .withIdentity(jobName, quartzJob.group())
                .withDescription(quartzJob.description())
                .storeDurably(true)
                .build();
        if (quartzJob.allowConcurrent() || detail.isConcurrentExecutionDisallowed()) {
            return detail;
        }
        Class<? extends Job> executionClass = detail.isPersistJobDataAfterExecution()
                ? NonConcurrentJob.Persisting.class : NonConcurrentJob.class;
        return detail.getJobBuilder()
                .ofType(executionClass)
                .usingJobData(NonConcurrentJob.DELEGATE_CLASS, jobClass.getName())
                .build();
    }

    /**
     * 为指定任务生成触发器。解析后的 Cron 优先，未指定 Cron 时使用正数毫秒间隔。
     *
     * @param clazz 非空 Quartz 执行类
     * @param jobName 任务的实际名称
     * @param quartzJob 提供分组、时间配置和日志选项的注解
     * @param finalCron 选定的 Cron 配置，可空或带占位符
     * @param cronConvert 解析 Cron 占位符的非空函数
     * @param method 方法任务的目标方法，类任务时为空
     * @param targetClass 声明业务方法的类型，缺省时使用执行类
     * @return 绑定到任务键的 Quartz 触发器
     * @throws IllegalArgumentException Cron、时区或固定间隔无效
     */
    public static Trigger getTrigger(Class<?> clazz, String jobName, Easy4jQzJob quartzJob, String finalCron, Function<String, String> cronConvert, Method method, Class<?> targetClass) {
        String triggerName = getTriggerName(jobName);
        String group = quartzJob.group();
        String s = quartzJob.timeZone();
        String description = quartzJob.description();

        TriggerBuilder<Trigger> triggerBuilder = TriggerBuilder.newTrigger()
                .forJob(JobKey.jobKey(jobName, group))
                .withIdentity(triggerName, group);

        String cronExpression = StrUtil.isBlank(finalCron) ? null : cronConvert.apply(finalCron);
        if (StrUtil.isNotBlank(cronExpression)) {
            if (!isValidCronExpression(cronExpression)) {
                throw new IllegalArgumentException("the job " + jobName + "'s cron " + cronExpression + " is not valid , please check");
            }
            try {
                triggerBuilder.withSchedule(CronScheduleBuilder.cronSchedule(cronExpression)
                        .withMisfireHandlingInstructionFireAndProceed()
                        .inTimeZone(DateUtil.getTimeZone(s)));
            } catch (UnrecognizedTimeZoneException e) {
                throw new IllegalArgumentException("Quartz 任务 " + group + "." + jobName + " 的时区无效: " + s, e);
            }
        } else if (quartzJob.fixedRate() > 0) {
            triggerBuilder.withSchedule(SimpleScheduleBuilder.simpleSchedule()
                    .withIntervalInMilliseconds(quartzJob.fixedRate())
                    .repeatForever());
        } else {
            throw new IllegalArgumentException("Job " + jobName + " must specify cron or fixedRate");
        }
        triggerBuilder.withDescription(description);
        boolean printLog = quartzJob.printLog();
        String metricCountName = quartzJob.metricCountName();
        String metricTimeName = quartzJob.metricTimeName();
        String metricCountDesc = quartzJob.metricCountDesc();
        String metricTimeDesc = quartzJob.metricTimeDesc();
        JobDataMap jobDataMap = new JobDataMap();
        jobDataMap.put(QzConstant.PRINT_LOG, printLog);
        jobDataMap.put(QzConstant.METRIC_COUNT_NAME, metricCountName);
        jobDataMap.put(QzConstant.METRIC_TIME_NAME, metricTimeName);
        jobDataMap.put(QzConstant.METRIC_COUNT_DESC, metricCountDesc);
        jobDataMap.put(QzConstant.METRIC_TIME_DESC, metricTimeDesc);
        if (targetClass != null) {
            jobDataMap.put(QzConstant.QUARTZ_JOB_CLASS, targetClass.getName());
        } else {
            jobDataMap.put(QzConstant.QUARTZ_JOB_CLASS, clazz.getName());
        }
        if (method != null) {
            jobDataMap.put(QzConstant.QUARTZ_JOB_CLASS_METHOD, method.getName());
        }
        triggerBuilder.usingJobData(jobDataMap);
        return triggerBuilder.build();
    }

    /**
     * 订阅当前环境中的任务 Cron 配置，使后续变更能更新对应触发器。
     *
     * @param group Quartz 任务及触发器所属的分组
     * @param jobName Quartz 任务名称
     * @param triggerName Quartz 触发器名称
     * @param registry 当前容器的 Bean 定义注册器，运行时用于查找所属调度器
     * @return 当前获取到的 Cron 表达式
     */
    private String cronHotReload(String group, String jobName, String triggerName, BeanDefinitionRegistry registry) {
        String configKey = group + SP.DOT + jobName + ".cron";
        return ConfigCenterFactory.get(environment).subscribe(configKey, (key, expression, type) -> {
            if (!"2".equals(type) || !isValidCronExpression(expression)) {
                return;
            }
            try {
                Easy4jQzScheduler scheduler = registry instanceof BeanFactory beans
                        ? beans.getBean(Easy4jQzScheduler.class) : SpringUtil.getBean(Easy4jQzScheduler.class);
                if (!scheduler.getScheduler().getMetaData().isJobStoreClustered()) {
                    scheduler.updateCronTrigger(triggerName, group, expression);
                    return;
                }
                String lockKey = DigestUtil.md5Hex("quartz:lock:" + configKey);
                DbLock dbLock = Easy4j.getContext().get(DbLock.class);
                dbLock.lock(lockKey, 5, "Quartz Cron 热更新");
                try {
                    scheduler.updateCronTrigger(triggerName, group, expression);
                } finally {
                    dbLock.unLock(lockKey);
                }
            } catch (SchedulerException | RuntimeException e) {
                log.warn("更新 Quartz 触发器 {}.{} 的 Cron 失败", group, triggerName, e);
            }
        });
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }


    /**
     * 检查 Quartz Cron 表达式语法，支持将缺省值作为不可用配置处理。
     *
     * @param cronExpression 待检查的表达式，可为空
     * @return 非空白且 Quartz 可解析时返回 true
     */
    public static boolean isValidCronExpression(String cronExpression) {
        return StrUtil.isNotBlank(cronExpression) && CronExpression.isValidExpression(cronExpression);
    }
}
