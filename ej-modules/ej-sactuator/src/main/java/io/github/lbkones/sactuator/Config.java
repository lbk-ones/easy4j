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
package io.github.lbkones.sactuator;

import io.github.lbkones.common.module.ModuleBoolean;
import io.github.lbkones.pure.system.SysConstant;
import io.micrometer.core.aop.CountedAspect;
import io.micrometer.core.aop.TimedAspect;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Config {

    @Bean
    public CacheEndpoint cacheEndpoint() {
        return new CacheEndpoint();
    }


    @Configuration(proxyBeanMethods = false)
    @ModuleBoolean(SysConstant.EASY4J_METRICS_ENABLE + ":true")
    public static class MeterConfig {
        
        @Bean
        public DefaultMetricsProvider metricsProvider(MeterRegistry meterRegistry) {
            return new DefaultMetricsProvider(meterRegistry);
        }

        @Bean
        public TimedAspect timedAspect(MeterRegistry registry) {
            return new TimedAspect(registry);
        }

        @Bean
        public CountedAspect countedAspect(MeterRegistry registry) {
            return new CountedAspect(registry);
        }

    }


}
