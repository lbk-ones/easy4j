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
package easy4j.infra.base.starter.runner;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.base.starter.env.EnvironmentResource;
import easy4j.infra.common.utils.SysLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;

import java.time.Duration;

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

    @Override
    public void ready(ConfigurableApplicationContext context, Duration timeTaken) {
        Easy4j.registerContext(context, application);
        closeEnvironmentScope();
        startupEnvironment = null;
        Easy4j.ready();
        Logger logger = LoggerFactory.getLogger(this.getClass());
        long seconds = timeTaken.getSeconds();
        logger.info(SysLog.compact("系统启动耗时---{}", seconds + "s"));
    }

    @Override
    public void construct(SpringApplication application, String[] args) {
        this.application = application;
        if (application.getMainApplicationClass() == null) {
            application.setMainApplicationClass(Easy4j.mainApplicationClass(application));
        }
    }

    @Override
    public void environmentPrepared(ConfigurableEnvironment environment) {
        closeEnvironmentScope();
        startupEnvironment = environment;
        environmentScope = Easy4j.useEnvironment(environment);
    }

    @Override
    public void contextPrepared(ConfigurableApplicationContext context) {
        closeEnvironmentScope();
        startupEnvironment = context.getEnvironment();
        environmentScope = Easy4j.useApplicationContext(context);
        EnvironmentResource.attach(context);
    }

    private void closeEnvironmentScope() {
        if (environmentScope != null) {
            environmentScope.close();
            environmentScope = null;
        }
    }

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
        logger.error(SysLog.compact("系统启动失败"));
    }
}
