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
package io.github.lbkones.scgateway;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.SentinelGatewayFilter;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.exception.SentinelGatewayBlockExceptionHandler;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import io.github.lbkones.base.starter.env.Easy4j;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.webflux.autoconfigure.error.ErrorWebFluxAutoConfiguration;
import org.springframework.cloud.gateway.event.RefreshRoutesResultEvent;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.reactive.result.view.ViewResolver;

import jakarta.annotation.PostConstruct;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 装配网关的流控规则、请求过滤器及统一异常处理。路由由当前应用提供，
 * Sentinel 的规则和回调由进程共享。
 *
 * @author bokun.li
 * @date 2025-06-15
 */
@Slf4j
@Configuration
@AutoConfigureBefore(value = ErrorWebFluxAutoConfiguration.class)
public class Config {

    private static final String SENTINEL_ENABLED = "spring.cloud.sentinel.enabled";
    private static final String GATEWAY_ENABLED = "spring.cloud.sentinel.scg.enabled";

    @Autowired
    private RouteLocator routeLocator;

    @Autowired
    private Environment environment;

    private volatile List<String> routeIds = List.of();
    private final Map<String, GatewayFlowRule> defaultRules = new HashMap<>();
    private boolean sentinelEnabled;

    /**
     * 返回最近一次成功刷新后的完整路由快照，首次加载完成前为空。
     *
     * @return 路由标识副本，调用方修改不影响规则
     * @author bokun.li
     * @date 2025-06-15
     */
    public List<String> getAllRouteIds() {
        return new ArrayList<>(routeIds);
    }


    /**
     * 检查指定routeId是否存在
     *
     * @author bokun.li
     * @date 2025-06-15
     */
    public boolean existsRouteId(String routeId) {
        return getAllRouteIds().contains(routeId);
    }


    /**
     * 开启 Sentinel 和网关保护时装配全局过滤器。
     *
     * @return 在路由转发前检查流量配额的过滤器
     * @author bokun.li
     * @date 2025-06-15
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @ConditionalOnProperty(name = {SENTINEL_ENABLED, GATEWAY_ENABLED}, havingValue = "true", matchIfMissing = true)
    public GlobalFilter sentinelGatewayFilter() {
        return new SentinelGatewayFilter();
    }

    /**
     * 在网关发布成功事件后读取已更新的路由缓存，失败事件继续使用原来的规则。
     *
     * @param event 当前网关路由缓存的刷新结果
     */
    @EventListener
    public void onRoutesRefreshed(RefreshRoutesResultEvent event) {
        if (event.isSuccess() && event.getSource() == routeLocator) {
            initGatewayRules();
        }
    }

    /**
     * 收集整批路由后再初始化流控。异步发现未完成时不提前发布空规则，也不阻塞事件线程。
     *
     * @author bokun.li
     * @date 2025-06-15
     */
    public void initGatewayRules() {
        routeLocator.getRoutes().map(Route::getId).collectList()
                .subscribe(this::applyGatewayRules, error -> log.warn("网关路由读取失败，保留原流控规则", error));
    }

    /**
     * 串行合并本应用的默认规则。业务或控制台已替换的规则在路由刷新后仍优先。
     *
     * @param ids 网关当前缓存中的全部路由标识
     */
    private synchronized void applyGatewayRules(List<String> ids) {
        if (routeIds.equals(ids)) {
            return;
        }
        if (!sentinelEnabled) {
            routeIds = List.copyOf(ids);
            return;
        }
        int qps = Easy4j.getEjSysPropertiesFromEnv(environment).getScaGatewayFlowQps();
        var existing = GatewayRuleManager.getRules();
        Set<GatewayFlowRule> rules = new HashSet<>(existing);
        Set<String> active = new HashSet<>(ids);
        /*
         * Sentinel 的规则表由进程共享。只撤销本实例生成且已随路由下线的规则，
         * 不移除同名的自定义规则，也不在每次服务心跳后重置人工调整的阈值。
         */
        rules.removeIf(rule -> !active.contains(rule.getResource()) && defaultRules.get(rule.getResource()) == rule);
        defaultRules.keySet().retainAll(active);
        Set<String> configured = new HashSet<>(routeIds);
        rules.forEach(rule -> configured.add(rule.getResource()));
        for (String id : ids) {
            if (configured.add(id)) {
                var rule = new GatewayFlowRule(id).setCount(qps).setGrade(RuleConstant.FLOW_GRADE_QPS);
                defaultRules.put(id, rule);
                rules.add(rule);
            }
        }
        if (!rules.equals(existing)) {
            GatewayRuleManager.loadRules(rules);
        }
        routeIds = List.copyOf(ids);
    }

    /**
     * 初始化网关阻断响应。普通 HTTP 代理会显式关闭 Sentinel，此时保留已有进程级回调和规则。
     *
     * @author bokun.li
     * @date 2025-06-15
     */
    @PostConstruct
    public void initBlockHandlers() {
        sentinelEnabled = environment.getProperty(SENTINEL_ENABLED, Boolean.class, true)
                && environment.getProperty(GATEWAY_ENABLED, Boolean.class, true);
        if (sentinelEnabled) {
            GatewayCallbackManager.setBlockHandler(new CustomBlockRequestHandler());
        }
    }

    /**
     * 网关跨域
     *
     * @author bokun.li
     * @date 2025-06-15
     */
    @Bean
    public CorsWebFilter corsFilter() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.addAllowedHeader("*");
        config.addAllowedMethod("*");
        config.addAllowedOriginPattern("*");
        source.registerCorsConfiguration("/**", config);
        return new CorsWebFilter(source);
    }

    /**
     * 在通用网关错误处理之前识别流控异常。已有专用处理器时使用应用提供的实现。
     *
     * @param resolvers 当前应用可用的视图解析器，允许空列表
     * @param codecs WebFlux 服务端编解码器配置
     * @return 调用 Sentinel 网关回调且对普通异常继续传递的处理器
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = {SENTINEL_ENABLED, GATEWAY_ENABLED}, havingValue = "true", matchIfMissing = true)
    public SentinelGatewayBlockExceptionHandler sentinelGatewayBlockExceptionHandler(
            List<ViewResolver> resolvers, ServerCodecConfigurer codecs) {
        /*
         * 初始化器会排除 Alibaba 的重复网关装配，仅登记阻断回调不会触发它。
         * 让适配器先处理阻断异常，避免通用处理器把限流误报为 A00061。
         */
        return new SentinelGatewayBlockExceptionHandler(resolvers, codecs);
    }

    @Bean
    @Order(-2)
    public GlobalFluxExceptionHandler globalFluxExceptionHandler() {
        return new GlobalFluxExceptionHandler();
    }
}
