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

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.handler.HandlerCatalog;
import io.github.lbkones.schedule.history.ExecutionTrace;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.schedule.rpc.TaskRpc;
import io.github.lbkones.schedule.worker.TaskWorker;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.nacos.NacosRegistryConfig;
import io.github.lbkones.configapi.ConfigCenterFactory;
import io.github.lbkones.pure.core.Assert;
import org.quartz.JobDetail;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.quartz.autoconfigure.QuartzAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 按所属容器的统一配置装配调度中心或工作节点。两种角色共享处理器扫描、
 * 独立的 RPC 端点和异步明细入口，只有中心接管 Quartz 触发器。
 */
@AutoConfiguration(after = QuartzAutoConfiguration.class)
@ConditionalOnClass(Scheduler.class)
public class Config {
    private static final String NODE_REGISTRY_BEAN = "scheduleRegistry";
    /*
     * 节点租约覆盖连续三个心跳周期，允许工作节点短暂的上报延迟。
     */
    private static final int LEASE_HEARTBEATS = 3;

    /**
     * 在扫描及环境预处理阶段判断角色，使用与运行时相同的绑定规则。
     *
     * @param environment 当前应用环境
     * @return 仅执行工作节点职责时返回真
     */
    static boolean worker(Environment environment) {
        return Easy4j.getEjSysPropertiesFromEnv(environment).getSchedule().getRole() == ScheduleProperties.Role.WORKER;
    }

    /**
     * 注册触发器也会访问任务表，扫描和启动两个阶段必须使用同一判断。
     * 内存任务不依赖数据库，继续由原有生命周期管理。
     *
     * @param environment 当前应用环境，未显式配置时沿用框架的 JDBC 默认值
     * @return 全局关闭自动建表且使用 JDBC 存储时返回真
     */
    static boolean isJdbcSchedulingDisabled(Environment environment) {
        return Easy4j.isDbAutoDdlDisabled(environment)
                && ScheduleConstants.JDBC.equalsIgnoreCase(
                        environment.getProperty(ScheduleConstants.JOB_STORE_TYPE, ScheduleConstants.JDBC));
    }

    /**
     * 提取统一配置中的调度选项，并在创建线程和监听端口前检查参数。
     *
     * @param environment 当前环境
     * @return 当前应用独享的启动配置
     * @throws IllegalArgumentException 容量或时限配置无效
     */
    @Bean
    public ScheduleProperties scheduleOptions(Environment environment) {
        ScheduleProperties options = Easy4j.getEjSysPropertiesFromEnv(environment).getSchedule();
        Assert.isTrue(options.getPort() >= 0 && options.getPort() <= ScheduleProperties.MAX_PORT,
                "easy4j.schedule.port 必须在 0 到 " + ScheduleProperties.MAX_PORT + " 之间");
        Assert.notBlank(options.getNamespace(), "easy4j.schedule.namespace 不能为空");
        Assert.isTrue(options.getNodeId() == null || options.getNodeId().length() <= ScheduleConstants.MAX_NODE_ID_LENGTH,
                "easy4j.schedule.node-id 不能超过 " + ScheduleConstants.MAX_NODE_ID_LENGTH + " 个字符");
        Assert.isTrue(options.getHeartbeatMillis() > 0 && options.getWorkerThreads() > 0
                        && options.getRpcTimeoutMillis() > 0 && options.getTimeoutMillis() > 0
                        && options.getQueueCapacity() > 0 && options.getMaxPending() > 0,
                "easy4j.schedule 的心跳周期、并发数、超时和队列容量必须为正数");
        Assert.isTrue(options.getShardMaxInFlight() >= 1 && options.getShardMaxInFlight() <= 4096,
                "easy4j.schedule.shard-max-in-flight 必须在 1 到 4096 之间");
        Assert.isTrue(options.getShardRetryLimit() >= 0 && options.getShardRetryLimit() <= 10,
                "easy4j.schedule.shard-retry-limit 必须在 0 到 10 之间");
        Assert.isTrue(options.getShardRetryDelayMillis() >= 1 && options.getShardRetryDelayMillis() <= 5000,
                "easy4j.schedule.shard-retry-delay-millis 必须在 1 到 5000 之间");
        Assert.isTrue(options.getShardFailureThreshold() >= 0,
                "easy4j.schedule.shard-failure-threshold 不能小于 0");
        Assert.isTrue(options.getShardHistorySample() > 0,
                "easy4j.schedule.shard-history-sample 必须为正数");
        return options;
    }

    /**
     * 从扫描结果构建当前进程的唯一处理器目录。
     *
     * @param application 包含已注册处理器实例的应用容器
     * @return 供本机回退和远程执行共用的目录
     */
    @Bean
    public HandlerCatalog scheduleHandlers(ApplicationContext application) {
        /*
         * 显式收集 Class<?>，保留扫描顺序并去重，避免流推断把不同 Handler 的通配符捕获成单一类型。
         */
        Set<Class<?>> types = new LinkedHashSet<>();
        var definitions = application.getBeansOfType(ScheduleJobProcessor.HandlerType.class);
        for (ScheduleJobProcessor.HandlerType definition : definitions.values()) {
            types.add(definition.type());
        }
        return new HandlerCatalog(application, types);
    }

    /**
     * 为调度使用独立的 RPC 生命周期，不覆盖应用原有服务。
     *
     * @param options 调度配置
     * @param environment 应用环境
     * @return 延迟绑定网络的端点
     */
    @Bean
    public TaskRpc taskRpc(ScheduleProperties options, Environment environment) {
        return new TaskRpc(options, Easy4j.getEjSysPropertiesFromEnv(environment).getRpc());
    }

    /**
     * 优先采用业务提供的同名客户端，否则由共享工厂按调度配置创建独立客户端。
     *
     * @param options 调度选项
     * @param sources 可选主数据源
     * @param environment 当前应用环境
     * @return 注册客户端，JDBC 模式禁用自动建表或无主库时返回空
     * @throws IllegalArgumentException 后端类型不支持或未指定 Nacos 地址
     */
    @Bean(name = NODE_REGISTRY_BEAN)
    @ConditionalOnMissingBean(name = NODE_REGISTRY_BEAN)
    public Registry scheduleRegistry(ScheduleProperties options, ObjectProvider<DataSource> sources,
                                     Environment environment) {
        RegisterType type = RegisterType.parse(options.getRegisterType());
        Assert.isTrue(type == RegisterType.JDBC || type == RegisterType.NACOS,
                "easy4j.schedule.register-type 只支持 JDBC 或 NACOS");
        RegistryConfig config = new RegistryConfig();
        config.setRegisterType(type);
        DataSource source = null;
        if (type == RegisterType.JDBC) {
            source = sources.getIfUnique();
            if (source == null || Easy4j.isDbAutoDdlDisabled(environment)) {
                return null;
            }
        } else {
            /*
             * Worker 可以不引入业务数据源。专用地址及分组优先，不从 RPC 注册实例取得连接。
             */
            NacosRegistryConfig nacos = new NacosRegistryConfig(NacosPropetiesParse.forRegistry(
                    Easy4j.getEjSysPropertiesFromEnv(environment), options.getRegistryNacos()));
            Assert.notBlank(nacos.getServerAddr(), "请设置 easy4j.schedule.registry-nacos.server-addr 或 easy4j.nacos-url");
            config.setRegistryNacos(nacos);
        }
        return RegistryFactory.createNodeRegistry(config, source, options.getNamespace(),
                Math.multiplyExact(options.getHeartbeatMillis(), LEASE_HEARTBEATS));
    }

    /**
     * 仅选取调度专用的注册中心，避免把同容器内业务 RPC 管理的实例一同关闭。
     * 无数据源时 Spring 可能为工厂方法返回的空值创建占位 Bean。
     *
     * @param application 当前调度服务所属容器
     * @return 绑定到当前调度服务的注册实例，单机运行时可能为空
     */
    private Registry registry(ApplicationContext application) {
        return application.getBean(NODE_REGISTRY_BEAN) instanceof Registry registry ? registry : null;
    }

    /**
     * 选择执行历史的唯一出口，工作节点只远程回传，中心只写本地数据库。
     *
     * @param options 调度配置
     * @param sources 可选中心数据源
     * @param environment 自动建表开关所在环境
     * @param rpc 工作节点回传的通信端点
     * @return 随容器销毁的异步队列和维护任务
     */
    @Bean
    public JobHistory jobHistory(ScheduleProperties options, ObjectProvider<DataSource> sources,
                                 Environment environment, TaskRpc rpc) {
        if (options.getRole() == ScheduleProperties.Role.WORKER) {
            return new JobHistory(rpc::report, options.getQueueCapacity());
        }
        boolean enabled = !Easy4j.isDbAutoDdlDisabled(environment);
        return new JobHistory(enabled ? sources.getIfUnique() : null, enabled, options.getRetentionDays(),
                options.getQueueCapacity(), options.getTimeoutMillis(), options.getNamespace());
    }

    /**
     * 装配中心并在调度器启动前登记路由和本机历史监听器。
     *
     * @param scheduler 当前应用的 Quartz 调度器
     * @param options 调度选项
     * @param application 当前应用容器
     * @param handlers 本机处理器
     * @param history 明细写入器
     * @param rpc 调度专用传输
     * @return 本机分发中心
     * @throws SchedulerException 无法登记调度上下文或监听器
     */
    @Bean
    @ConditionalOnProperty(name = ScheduleConstants.ROLE_PROPERTY, havingValue = ScheduleConstants.CENTER_ROLE,
            matchIfMissing = true)
    public DispatchCenter dispatchCenter(Scheduler scheduler, ScheduleProperties options, ApplicationContext application,
                                         HandlerCatalog handlers, JobHistory history, TaskRpc rpc) throws SchedulerException {
        var registry = registry(application);
        var center = new DispatchCenter(options, handlers, history, rpc, registry,
                ConfigCenterFactory.get(application.getEnvironment()));
        try {
            scheduler.getContext().put(DispatchCenter.class.getName(), center);
            scheduler.getListenerManager().addJobListener(new ExecutionTrace.LocalListener(history));
            center.start(application.getBeansOfType(JobDetail.class).values());
            return center;
        } catch (RuntimeException | SchedulerException failure) {
            center.close();
            throw failure;
        }
    }

    /**
     * 只在工作节点角色下启动工作池，禁止在缺失注册库时作为孤立节点运行。
     *
     * @param options 调度配置
     * @param application 当前容器
     * @param handlers 本机处理器
     * @param history 异步回传入口
     * @param rpc 任务受理端点
     * @return 由容器托管的工作节点
     * @throws IllegalStateException 未提供可用注册库
     */
    @Bean
    @ConditionalOnProperty(name = ScheduleConstants.ROLE_PROPERTY, havingValue = ScheduleConstants.WORKER_ROLE)
    public TaskWorker taskWorker(ScheduleProperties options, ApplicationContext application, HandlerCatalog handlers,
                                 JobHistory history, TaskRpc rpc) {
        Registry registry = registry(application);
        if (registry == null) {
            throw new IllegalStateException("调度 Worker 需要可用的注册中心，请检查数据源和自动建表开关");
        }
        return new TaskWorker(options, handlers, history, rpc, registry);
    }

    /**
     * 暴露中心端调度操作入口。
     *
     * @param scheduler 容器中的 Quartz 调度器
     * @return 调度操作 API
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = ScheduleConstants.ROLE_PROPERTY, havingValue = ScheduleConstants.CENTER_ROLE,
            matchIfMissing = true)
    public Easy4jScheduler schedulerApi(Scheduler scheduler) {
        return new Easy4jScheduler(scheduler);
    }

    /**
     * 在根容器刷新时完成任务刷新和启动。
     *
     * @param scheduler 应用调度器
     * @param api 调度操作入口
     * @return 根容器刷新监听器
     */
    @Bean
    @ConditionalOnProperty(name = ScheduleConstants.ROLE_PROPERTY, havingValue = ScheduleConstants.CENTER_ROLE,
            matchIfMissing = true)
    public ScheduleJobStart scheduleRunner(Scheduler scheduler, Easy4jScheduler api) {
        return new ScheduleJobStart(scheduler, api);
    }
}
