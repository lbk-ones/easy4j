/**
 * Copyright 2018-2021 The OpenTracing Authors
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
package io.github.lbkones.jaeger.spring.starter;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.jaeger.spring.autoconfig.TracerAutoConfiguration;
import io.github.lbkones.jaeger.spring.starter.customizers.HigherBitTracerBuilderCustomizer;
import io.github.lbkones.jaeger.spring.starter.customizers.TraceContextCodecTracerBuilderCustomizer;
import io.github.lbkones.jaeger.spring.starter.customizers.B3CodecTracerBuilderCustomizer;
import io.github.lbkones.jaeger.spring.starter.customizers.ExpandExceptionLogsTracerBuilderCustomizer;
import io.jaegertracing.internal.JaegerTracer;
import io.jaegertracing.internal.metrics.Metrics;
import io.jaegertracing.internal.metrics.NoopMetricsFactory;
import io.jaegertracing.internal.reporters.CompositeReporter;
import io.jaegertracing.internal.reporters.LoggingReporter;
import io.jaegertracing.internal.samplers.*;
import io.jaegertracing.spi.MetricsFactory;
import io.jaegertracing.spi.Reporter;
import io.jaegertracing.spi.Sampler;
import io.jaegertracing.spi.Sender;
import org.apache.thrift.transport.TTransportException;
import org.springframework.beans.factory.annotation.Autowired;
import io.opentracing.Tracer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import io.github.lbkones.pure.text.StrUtil;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;

/**
 * 应用显式开启 Jaeger 后创建本地追踪器和上报组件。未开启时不连接采集端，
 * 已声明追踪器时由业务应用自行管理，避免重复创建上报线程。
 */
@AutoConfiguration(before = TracerAutoConfiguration.class)
@ConditionalOnClass(JaegerTracer.class)
@ConditionalOnMissingBean(Tracer.class)
@ConditionalOnBooleanProperty("opentracing.jaeger.enabled")
@EnableConfigurationProperties(JaegerConfigurationProperties.class)
public class JaegerAutoConfiguration {

    @Autowired(required = false)
    private List<TracerBuilderCustomizer> tracerCustomizers = Collections.emptyList();

    /**
     * 按当前应用配置创建追踪器。容器销毁该实例时由 Jaeger 释放内部资源。
     *
     * @param sampler 采样策略
     * @param reporter 已启用的上报组件
     * @param metrics 追踪指标
     * @param properties 绑定到当前应用的服务名与标签
     * @return 容器共享的追踪器
     */
    @Bean
    public Tracer tracer(Sampler sampler, Reporter reporter, Metrics metrics,
                         JaegerConfigurationProperties properties) {

        final JaegerTracer.Builder builder =
                new JaegerTracer.Builder(properties.getServiceName())
                        .withReporter(reporter)
                        .withSampler(sampler)
                        .withTags(properties.determineTags())
                        .withScopeManager(new TtlScopeManager())
                        .withMetrics(metrics);

        tracerCustomizers.forEach(c -> c.customize(builder));

        return builder.build();
    }

    @ConditionalOnMissingBean
    @Bean
    public Reporter reporter(JaegerConfigurationProperties properties,
                             Metrics metrics,
                             @Autowired(required = false) ReporterAppender reporterAppender) {

        List<Reporter> reporters = new LinkedList<>();
        JaegerConfigurationProperties.RemoteReporter remoteReporter = properties.getRemoteReporter();

        JaegerConfigurationProperties.HttpSender httpSender = properties.getHttpSender();
        if (!StrUtil.isEmpty(httpSender.getUrl())) {
            reporters.add(getHttpReporter(metrics, remoteReporter, httpSender));
        } else {
            reporters.add(getUdpReporter(metrics, remoteReporter, properties.getUdpSender()));
        }

        // default close
        if (properties.isLogSpans()) {
            reporters.add(new LoggingReporter());
        }

        if (reporterAppender != null) {
            reporterAppender.append(reporters);
        }

        return new CompositeReporter(reporters.toArray(new Reporter[reporters.size()]));
    }

    private Reporter getUdpReporter(Metrics metrics,
                                    JaegerConfigurationProperties.RemoteReporter remoteReporter,
                                    JaegerConfigurationProperties.UdpSender udpSenderProperties) {
        io.jaegertracing.thrift.internal.senders.UdpSender udpSender = null;
        try {
            udpSender = new io.jaegertracing.thrift.internal.senders.UdpSender(
                    udpSenderProperties.getHost(), udpSenderProperties.getPort(),
                    udpSenderProperties.getMaxPacketSize());
        } catch (TTransportException e) {
            throw new RuntimeException(e);
        }

        return createReporter(metrics, remoteReporter, udpSender);
    }

    /**
     * 为 HTTP 采集端解析地址与认证。简写可指定用户名密码或单段令牌，
     * 没有简写凭据时仍先尝试旧的用户名密码，再使用旧令牌。
     *
     * @param metrics 追踪指标
     * @param remoteReporter 上报队列和刷新设置
     * @param httpSenderProperties HTTP 采集端配置
     * @return 由追踪器管理的远端报告器
     * @throws RuntimeException 无法构造 HTTP 发送器
     */
    private Reporter getHttpReporter(Metrics metrics,
                                     JaegerConfigurationProperties.RemoteReporter remoteReporter,
                                     JaegerConfigurationProperties.HttpSender httpSenderProperties) {
        ConnectionString endpoint = ConnectionString.parse(httpSenderProperties.getUrl());
        io.jaegertracing.thrift.internal.senders.HttpSender.Builder builder =
                new io.jaegertracing.thrift.internal.senders.HttpSender.Builder(endpoint.url());
        if (httpSenderProperties.getMaxPayload() != null) {
            builder = builder.withMaxPacketSize(httpSenderProperties.getMaxPayload());
        }
        if (endpoint.username() != null) {
            builder.withAuth(endpoint.username(), endpoint.password());
        } else if (endpoint.password() != null) {
            builder.withAuth(endpoint.password());
        } else if (!StrUtil.isEmpty(httpSenderProperties.getUsername())
                && !StrUtil.isEmpty(httpSenderProperties.getPassword())) {
            builder.withAuth(httpSenderProperties.getUsername(), httpSenderProperties.getPassword());
        } else if (!StrUtil.isEmpty(httpSenderProperties.getAuthToken())) {
            builder.withAuth(httpSenderProperties.getAuthToken());
        }

        try {
            return createReporter(metrics, remoteReporter, builder.build());
        } catch (TTransportException e) {
            throw new RuntimeException(e);
        }
    }


    private Reporter createReporter(Metrics metrics,
                                    JaegerConfigurationProperties.RemoteReporter remoteReporter, Sender udpSender) {
        io.jaegertracing.internal.reporters.RemoteReporter.Builder builder =
                new io.jaegertracing.internal.reporters.RemoteReporter.Builder()
                        .withSender(udpSender)
                        .withMetrics(metrics);

        if (remoteReporter.getFlushInterval() != null) {
            builder.withFlushInterval(remoteReporter.getFlushInterval());
        }
        if (remoteReporter.getMaxQueueSize() != null) {
            builder.withMaxQueueSize(remoteReporter.getMaxQueueSize());
        }

        return builder.build();
    }

    @ConditionalOnMissingBean
    @Bean
    public Metrics metrics(MetricsFactory metricsFactory) {
        return new Metrics(metricsFactory);
    }

    @ConditionalOnMissingBean
    @Bean
    public MetricsFactory metricsFactory() {
        return new NoopMetricsFactory();
    }

    /**
     * Decide on what Sampler to use based on the various configuration options in
     * JaegerConfigurationProperties Fallback to ConstSampler(true) when no Sampler is configured
     */
    @ConditionalOnMissingBean
    @Bean
    public Sampler sampler(JaegerConfigurationProperties properties, Metrics metrics) {
        if (properties.getConstSampler().getDecision() != null) {
            return new ConstSampler(properties.getConstSampler().getDecision());
        }

        if (properties.getProbabilisticSampler().getSamplingRate() != null) {
            return new ProbabilisticSampler(properties.getProbabilisticSampler().getSamplingRate());
        }

        if (properties.getRateLimitingSampler().getMaxTracesPerSecond() != null) {
            return new RateLimitingSampler(properties.getRateLimitingSampler().getMaxTracesPerSecond());
        }

        if (!StrUtil.isEmpty(properties.getRemoteControlledSampler().getHostPort())) {
            JaegerConfigurationProperties.RemoteControlledSampler samplerProperties
                    = properties.getRemoteControlledSampler();

            String hostPort = samplerProperties.getHostPort();

            if (samplerProperties.getHost() != null && !samplerProperties.getHost().isEmpty()) {
                hostPort = samplerProperties.getHost() + ":" + samplerProperties.getPort();
            }

            return new RemoteControlledSampler.Builder(properties.getServiceName())
                    .withSamplingManager(new HttpSamplingManager(hostPort))
                    .withInitialSampler(
                            new ProbabilisticSampler(samplerProperties.getSamplingRate()))
                    .withMetrics(metrics)
                    .build();
        }

        //fallback to sampling every trace
        return new ConstSampler(true);
    }

    @Configuration
    //@ConditionalOnProperty(value = "opentracing.jaeger.enable-b3-propagation")
    public static class B3CodecConfiguration {

        @Bean
        public TracerBuilderCustomizer b3CodecJaegerTracerCustomizer() {
            return new B3CodecTracerBuilderCustomizer();
        }
    }

    @Configuration
    @ConditionalOnProperty(value = "opentracing.jaeger.enable-w3c-propagation")
    public static class TraceContextCodecConfiguration {

        @Bean
        public TracerBuilderCustomizer traceContextCodecJaegerTracerCustomizer() {
            return new TraceContextCodecTracerBuilderCustomizer();
        }
    }

    @Configuration
    //@ConditionalOnProperty(value = "opentracing.jaeger.enable-128-bit-traces")
    public static class HigherBitTraceConfiguration {
        @Bean
        public TracerBuilderCustomizer higherBitJaegerTracerCustomizer() {
            return new HigherBitTracerBuilderCustomizer();
        }
    }

    // default expand
    @Configuration
    //@ConditionalOnProperty(value = "opentracing.jaeger.expand-exception-logs")
    public static class ExpandExceptionLogsConfiguration {

        @Bean
        public TracerBuilderCustomizer expandExceptionLogsJaegerTracerCustomizer() {
            return new ExpandExceptionLogsTracerBuilderCustomizer();
        }
    }
}
