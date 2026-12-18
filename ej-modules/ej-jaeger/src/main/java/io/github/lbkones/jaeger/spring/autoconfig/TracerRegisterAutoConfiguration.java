/**
 * Copyright 2018-2019 The OpenTracing Authors
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */
package io.github.lbkones.jaeger.spring.autoconfig;

import io.opentracing.Tracer;
import io.opentracing.util.GlobalTracer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;

/**
 * 将显式启用的追踪器提供给使用全局入口的 JDBC 驱动和日志转换器。
 * OpenTracing 的全局注册仅对当前类加载器首次注册生效，应用容器负责关闭自身的追踪器。
 */
@AutoConfiguration(after = TracerAutoConfiguration.class)
@ConditionalOnBooleanProperty("opentracing.jaeger.enabled")
@ConditionalOnBean(Tracer.class)
public class TracerRegisterAutoConfiguration {

    /**
     * 已有全局追踪器时保留它，避免覆盖宿主注册的实例。
     *
     * @param tracer 当前 Spring 应用的追踪器
     */
    public TracerRegisterAutoConfiguration(Tracer tracer) {
        GlobalTracer.registerIfAbsent(tracer);
    }
}
