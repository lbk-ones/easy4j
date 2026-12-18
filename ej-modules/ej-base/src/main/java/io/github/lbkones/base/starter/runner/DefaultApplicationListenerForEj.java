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
package io.github.lbkones.base.starter.runner;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * DefaultApplicationListenerForEj
 *
 * @author bokun.li
 * @date 2025-05
 */
public class DefaultApplicationListenerForEj implements ApplicationListenerForEj {

    private SpringApplication application;
    private ConfigurableEnvironment startupEnvironment;
    private Easy4j.EnvironmentScope environmentScope;
    private long startupNanos;
    private long contextPreparedNanos;
    private long contextStartedNanos;

    @Override
    public void starting() {
        startupNanos = System.nanoTime();
    }

    @Override
    public void started(ConfigurableApplicationContext context, Duration timeTaken) {
        contextStartedNanos = System.nanoTime();
    }

    /**
     * 登记已就绪的上下文，结束启动期绑定并记录启动耗时。
     *
     * @param context 本次处理所属的上下文
     * @param timeTaken Spring Boot 记录的启动时长
     */
    @Override
    public void ready(ConfigurableApplicationContext context, Duration timeTaken) {
        long readyNanos = System.nanoTime();
        Easy4j.registerContext(context, application);
        closeEnvironmentScope();
        startupEnvironment = null;
        Easy4j.ready();
        Logger logger = LoggerFactory.getLogger(this.getClass());
        long seconds = timeTaken.getSeconds();
        logger.info(LogUtil.compact("系统启动耗时---{}", seconds + "s"));
        logger.info(LogUtil.compact("启动分段耗时 环境准备 {}ms，容器初始化 {}ms，启动回调 {}ms"),
                TimeUnit.NANOSECONDS.toMillis(contextPreparedNanos - startupNanos),
                TimeUnit.NANOSECONDS.toMillis(contextStartedNanos - contextPreparedNanos),
                TimeUnit.NANOSECONDS.toMillis(readyNanos - contextStartedNanos));
    }

    /**
     * 记录启动应用，并在 Boot 未确定主类时从应用源补充主类。
     *
     * @param application 本轮启动的 Spring 应用实例
     * @param args 启动时传入的命令行参数
     */
    @Override
    public void construct(SpringApplication application, String[] args) {
        this.application = application;
        if (application.getMainApplicationClass() == null) {
            application.setMainApplicationClass(Easy4j.mainApplicationClass(application));
        }
    }

    /**
     * 在环境准备完毕时为启动线程建立临时环境作用域。
     *
     * @param environment 本次操作所属的 Spring 环境
     */
    @Override
    public void environmentPrepared(ConfigurableEnvironment environment) {
        closeEnvironmentScope();
        startupEnvironment = environment;
        environmentScope = Easy4j.useEnvironment(environment);
    }

    /**
     * 切换到所属应用上下文，并绑定该环境持有的资源。
     *
     * @param context 本次处理所属的上下文
     */
    @Override
    public void contextPrepared(ConfigurableApplicationContext context) {
        // 环境准备由后续 Spring 监听器处理，此时 Config Data 已加载完成。
        contextPreparedNanos = System.nanoTime();
        closeEnvironmentScope();
        startupEnvironment = context.getEnvironment();
        environmentScope = Easy4j.useApplicationContext(context);
        // 应用上下文就绪前登记资源持有关系，以便失败或关闭时释放该应用的资源。
        EnvironmentResource.attach(context);
    }

    /**
     * 释放本监听器建立的启动期环境作用域。
     */
    private void closeEnvironmentScope() {
        if (environmentScope != null) {
            environmentScope.close();
            environmentScope = null;
        }
    }

    /**
     * 启动失败时清理当前环境的资源与线程绑定，并将清理异常附加到启动异常。
     *
     * @param context 启动失败的上下文，创建前失败时为空
     * @param exception 导致应用启动失败的异常
     */
    @Override
    public void failed(ConfigurableApplicationContext context, Throwable exception) {
        try {
            EnvironmentResource.close(context, startupEnvironment);
        } catch (RuntimeException cleanup) {
            exception.addSuppressed(cleanup);
        } finally {
            closeEnvironmentScope();
            startupEnvironment = null;
        }
        Logger logger = LoggerFactory.getLogger(this.getClass());
        logger.error(LogUtil.compact("系统启动失败"));
    }
}
