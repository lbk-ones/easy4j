/*
 * Copyright 1999-2018 Alibaba Group Holding Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.sentinel.annotation2;

import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.EntryType;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aspect for methods with {@link SentinelResource} annotation.
 *
 * @author Eric Zhao
 */
@Aspect
public class SentinelResourceAspect extends FlowDegradeAspectSupport {
    private static final Map<String, String> CACHE_RULES = new ConcurrentHashMap<>();

    @Pointcut("@annotation(com.alibaba.csp.sentinel.annotation.SentinelResource)")
    public void degradeResourceAnnotationPointcut() {
    }

    @Around("degradeResourceAnnotationPointcut()")
    public Object invokeResourceWithSentinel(ProceedingJoinPoint pjp) throws Throwable {
        Method originMethod = resolveMethod(pjp);

        SentinelResource annotation = originMethod.getAnnotation(SentinelResource.class);
        if (annotation == null) {
            // Should not go through here.
            throw new IllegalStateException("Wrong state for FlowDegrade annotation");
        }
        String resourceName = getResourceName(annotation.value(), originMethod);
        initRules(resourceName,null,null,null,null,null);
        EntryType entryType = annotation.entryType();
        int resourceType = annotation.resourceType();
        Entry entry = null;
        try {
            entry = SphU.entry(resourceName, resourceType, entryType, pjp.getArgs());
            return pjp.proceed();
        } catch (BlockException ex) {
            return handleBlockException(pjp, annotation, ex);
        } catch (Throwable ex) {
            Class<? extends Throwable>[] exceptionsToIgnore = annotation.exceptionsToIgnore();
            // The ignore list will be checked first.
            if (exceptionsToIgnore.length > 0 && exceptionBelongsTo(ex, exceptionsToIgnore)) {
                throw ex;
            }
            if (exceptionBelongsTo(ex, annotation.exceptionsToTrace())) {
                traceException(ex);
                return handleFallback(pjp, annotation, ex);
            }

            // No fallback function can handle the exception, so throw it out.
            throw ex;
        } finally {
            if (entry != null) {
                entry.exit(1, pjp.getArgs());
            }
        }
    }

    /**
     * @param resourceName 资源名称
     */
    public static void initRules(String resourceName,Integer flowCount, Integer flowGrade, Double degradeCount, Integer degradeGrade, Integer degradeTime) {
        if (StrUtil.isBlank(resourceName)) {
            return;
        }
        String s = CACHE_RULES.get(resourceName);
        if (StrUtil.isNotBlank(s)) {
            return;
        }
        CACHE_RULES.put(resourceName, "true");

        // 初始化流控规则
        loadRule(resourceName, flowCount, flowGrade, degradeCount, degradeGrade, degradeTime);
    }

    /**
     * 加载资源配置
     *
     * @param resourceName 资源名称
     * @param flowCount    流控数量 100
     * @param flowGrade    流控类型 1、QPS 0、THREAD 默认1
     * @param degradeCount 熔断阈值，这里表示异常比例阈值为 0.5
     * @param degradeGrade 降级模式 0：平均响应时间，1：异常比例，2：异常次数 默认1
     * @param degradeTime  熔断时长，单位为秒 默认60秒
     */
    public static void loadRule(String resourceName, Integer flowCount, Integer flowGrade, Double degradeCount, Integer degradeGrade, Integer degradeTime) {

        List<FlowRule> flowRules = new ArrayList<>();
        FlowRule flowRule = new FlowRule();
        flowRule.setResource(resourceName); // 资源名称要与 @SentinelResource 中的 value 一致
        flowCount = flowCount != null ? flowCount : Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_FLOW_COUNT, Integer.class, 100);
        flowGrade = flowGrade != null ? flowGrade : Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_FLOW_GRADE_TYPE, Integer.class, 1);
        flowRule.setCount(flowCount); // 每秒允许通过的请求数
        flowRule.setGrade(flowGrade); // 限流模式为 QPS
        flowRules.add(flowRule);
        FlowRuleManager.loadRules(flowRules);

        degradeCount = degradeCount != null ? degradeCount : Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_DEGRADE_COUNT, Double.class, 0.5);
        degradeGrade = degradeGrade != null ? degradeGrade : Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_DEGRADE_GRADE_TYPE, Integer.class, 1);
        degradeTime = degradeTime != null ? degradeTime : Easy4j.getProperty(SysConstant.EASY4J_SENTINEL_DEGRADE_TIME, Integer.class, 60);
        // 初始化降级规则
        List<DegradeRule> degradeRules = new ArrayList<>();
        DegradeRule degradeRule = new DegradeRule();
        degradeRule.setResource(resourceName);
        degradeRule.setCount(degradeCount); // 熔断阈值，这里表示异常比例阈值为 0.5
        degradeRule.setGrade(degradeGrade); // 降级模式为异常比例
        degradeRule.setTimeWindow(degradeTime); // 熔断时长，单位为秒
        degradeRules.add(degradeRule);
        DegradeRuleManager.loadRules(degradeRules);
    }
}
