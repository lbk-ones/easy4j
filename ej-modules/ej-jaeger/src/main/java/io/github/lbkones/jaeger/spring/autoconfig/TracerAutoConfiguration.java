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

import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceAutoConfigure;
import io.github.lbkones.jaeger.opentracing.jdbc.TracingDataSource;
import io.github.lbkones.jaeger.opentracing.web.ServletFilterSpanDecorator;
import io.github.lbkones.jaeger.opentracing.web.TracingFilter;
import io.github.lbkones.jaeger.opentracing.web.decorator.NotStandardSpanDecorator;
import io.github.lbkones.jaeger.spring.starter.JaegerAutoConfiguration;
import io.github.lbkones.pure.jdbc.SqlType;
import io.opentracing.Tracer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 在应用显式启用 Jaeger 后为已有追踪器装配请求和 JDBC 拦截器。
 * 应用可提供自己的追踪器。连接池的创建与释放仍由原数据源负责。
 */
@AutoConfiguration(after = {JaegerAutoConfiguration.class, DataSourceAutoConfiguration.class,
        DruidDataSourceAutoConfigure.class})
@ConditionalOnBooleanProperty("opentracing.jaeger.enabled")
@ConditionalOnBean(Tracer.class)
public class TracerAutoConfiguration {

    /**
     * 独立加载 Servlet 相关类型，非 Web 应用无需引入 Servlet API。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    static class ServletTracingConfiguration {

        /**
         * 为入站请求添加标准标签和业务标签，沿用管理端点的跳过规则。
         *
         * @param tracer 当前应用已注册的追踪器
         * @return 仅属于当前 Servlet 应用的过滤器
         */
        @Bean
        @ConditionalOnBooleanProperty(name = "opentracing.jaeger.enable-web-filter", matchIfMissing = true)
        TracingFilter jaegerWebFilter(Tracer tracer) {
            return new TracingFilter(tracer, List.of(ServletFilterSpanDecorator.STANDARD_TAGS,
                    NotStandardSpanDecorator.NOT_STANDARD_TAGS), Pattern.compile("/actuator"));
        }
    }

    /**
     * 显式开启 JDBC 追踪且能确定主库时才包装数据源。无主库应用不触发连接池初始化。
     *
     * @param dataSource 业务应用提供的数据源
     * @param tracer 当前应用的追踪器
     * @return 使用原连接池的追踪数据源
     */
    @Bean(destroyMethod = "")
    @Primary
    @Qualifier("dataSource")
    @ConditionalOnSingleCandidate(DataSource.class)
    @ConditionalOnBooleanProperty("opentracing.jaeger.enable-datasource-filter")
    public DataSource dataSourceWrapper(DataSource dataSource, Tracer tracer) {
        return new TracingDataSource(tracer, dataSource, null, true, SqlType.getIgnoreStateMent());
    }
}
