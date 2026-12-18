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
package io.github.lbkones.jaeger.spring.logback;

import ch.qos.logback.classic.PatternLayout;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.context.event.ApplicationStartingEvent;
import org.springframework.context.ApplicationListener;

/**
 * 在应用启动时向 Logback 注册链路标识转换器，供日志格式解析时创建实例。
 * 注册表由 Logback 在当前类加载器内共享，监听器不持有转换器实例。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class ApplicationRunListener implements ApplicationListener<ApplicationStartingEvent> {

    /**
     * 日志系统初始化前注册转换器工厂，重复启动时沿用相同的占位符。
     *
     * @param event Spring Boot 发布的应用启动事件
     */
    @Override
    public void onApplicationEvent(ApplicationStartingEvent event) {
        PatternLayout.DEFAULT_CONVERTER_SUPPLIER_MAP.put(SysConstant.TRACE_ID_NAME, JaegerTraceIdConvert::new);
    }
}
