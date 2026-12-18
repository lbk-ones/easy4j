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
package io.github.lbkones.sentinel;

import io.github.lbkones.sentinel.annotation2.SentinelResourceAspect;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


/**
 * SentinelAutoConfiguration
 * 如果使用了 spring-cloud-starter-alibaba-sentinel模块则不加载这个类
 * @author bokun.li
 * @date 2025-05
 */
@Configuration
@ConditionalOnMissingClass(value = "com.alibaba.cloud.sentinel.custom.SentinelAutoConfiguration")
public class SentinelAutoConfiguration2 implements InitializingBean {

    @Override
    public void afterPropertiesSet() throws Exception {
        InitConfig.init();

    }



    // 支持 @FlowDegrade 注解的切面
    @Bean
    @ConditionalOnMissingBean
    public SentinelResourceAspect sentinelResourceAspect() {
        return new SentinelResourceAspect();
    }
}
