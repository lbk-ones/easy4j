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

import easy4j.infra.base.starter.env.Easy4j;
import org.quartz.Scheduler;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.quartz.QuartzAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * 在 Spring Boot 创建调度器后装配 Easy4j 的任务管理和启动回调。
 */
@AutoConfiguration(after = {QuartzAutoConfiguration.class})
@ConditionalOnClass(value = Scheduler.class)
public class Config implements InitializingBean {

    /**
     * 注册触发器也会访问任务表，扫描和启动两个阶段必须使用同一判断。
     * 内存任务不依赖数据库，继续由原有生命周期管理。
     *
     * @param environment 当前应用环境，未显式配置时沿用框架的 JDBC 默认值
     * @return 全局关闭自动建表且使用 JDBC 存储时返回真
     */
    static boolean isJdbcSchedulingDisabled(Environment environment) {
        return Easy4j.isDbAutoDdlDisabled(environment)
                && QzConstant.JDBC.equalsIgnoreCase(environment.getProperty("spring.quartz.job-store-type", QzConstant.JDBC));
    }

    @Bean
    @ConditionalOnMissingBean
    public Easy4jQzScheduler schedulerApi(Scheduler scheduler) {
        return new Easy4jQzScheduler(scheduler);
    }


    @Bean
    public QuartzJobStart quartzRunner(Scheduler scheduler) {
        return new QuartzJobStart(scheduler, schedulerApi(scheduler));
    }

    @Override
    public void afterPropertiesSet() throws Exception {

    }
}
