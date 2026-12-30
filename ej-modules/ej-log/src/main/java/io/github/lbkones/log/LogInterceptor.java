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
package io.github.lbkones.log;

import org.springframework.web.servlet.support.RequestContextUtils;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import io.github.lbkones.webmvc.AbstractEasy4JWebMvcHandler;
import io.github.lbkones.webmvc.CommonResponseBodyAdvice;
import io.github.lbkones.webmvc.filter.RequestWrapperFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.AntPathMatcher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.WebUtils;
import org.springframework.web.servlet.HandlerMapping;

import java.lang.reflect.Method;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 在 MVC 请求开始和完成时分别读取所属应用的日志规则，按注解和配置选择输出方式。
 * 派发之间只通过请求属性传递日志状态，完成时清理，配置不跨请求缓存。
 */
@Slf4j
public class LogInterceptor extends AbstractEasy4JWebMvcHandler {
    private static final String CONTEXT = LogInterceptor.class.getName() + ".context";
    private static final String ASYNC_BODY = LogInterceptor.class.getName() + ".asyncBody";
    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final Set<String> SENSITIVE = Set.of("password", "passwd", "token", "authorization", "secret");
    private static final LongAdder SUBMITTED = new LongAdder();
    private static final LongAdder REJECTED = new LongAdder();
    private static final LongAdder SAMPLED_OUT = new LongAdder();

    /**
     * 返回本进程的日志任务计数，便于监控线程池是否持续拒绝任务。
     */
    public static Map<String, Long> getWriteMetrics() {
        return Map.of("submitted", SUBMITTED.sum(), "rejected", REJECTED.sum(), "sampledOut", SAMPLED_OUT.sum());
    }

    private record RequestContext(SysLogRecord record, boolean database, boolean async, long started) { }

    private record CachedBody(ContentCachingRequestWrapper request, long contentLength) { }

    /**
     * 在请求所属的 Web 应用上下文中判断是否启用日志。关闭自动建表时不解析注解或路径规则，
     * 不建立日志上下文，因此后续异步派发和完成回调也不会采集、打印或写入日志。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param handlerMethod MVC 已解析的请求处理方法
     * @return 允许请求继续时返回 {@code true}
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        try (var scope = Easy4j.useApplicationContext(RequestContextUtils.findWebApplicationContext(request))) {
            if (Easy4j.isDbAutoDdlDisabled(null)) {
                return true;
            }
            return handleRequest(request, response, handlerMethod);
        }
    }

    /**
     * 按日志模式、过滤规则及采样设置建立请求日志状态。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param handlerMethod MVC 已解析的请求处理方法
     * @return 允许请求继续时返回 {@code true}
     */
    private boolean handleRequest(HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        Method method = handlerMethod.getMethod();
        RequestLog annotation = method.getAnnotation(RequestLog.class);
        if (request.getAttribute(CONTEXT) != null) {
            return true;
        }
        /*
         * 路径规则、写入方式和采样使用同一份配置，避免每次判断都重新绑定和匹配路径。
         */
        EjLogProperties properties = EjLogProperties.current();
        Map<String, String> rule = matchingRule(request, properties);
        String mode = resolveMode(rule, annotation);
        if ("OFF".equals(mode)) {
            return true;
        }
        boolean database = "DB".equals(mode);
        String writeMode = properties.getWriteMode();
        if (!"sync".equalsIgnoreCase(writeMode) && !"async".equalsIgnoreCase(writeMode)) {
            log.error("请求日志写入模式无效：{}，使用 sync", writeMode);
            writeMode = "sync";
        }
        boolean async = database && "async".equalsIgnoreCase(writeMode);
        /*
         * 同步写库和打印需要在请求开始前采样，避免未命中的请求产生写入。
         */
        if (annotation == null && !async
                && ThreadLocalRandom.current().nextDouble() >= samplingRate(rule, properties)) {
            SAMPLED_OUT.increment();
            return true;
        }
        String tag = StrUtil.blankToDefault(annotation == null ? null : annotation.tag(), request.getRequestURI());
        String description = StrUtil.blankToDefault(annotation == null ? null : annotation.tagDesc(),
                method.getDeclaringClass().getName() + "#" + method.getName());
        SysLogRecord record = DbLog.beginRequest(tag, description, database && !async);
        if (record != null) {
            if (async) {
                try {
                    DbLog.assignRequestId(record);
                } catch (Exception e) {
                    DbLog.detachRequest(record);
                    log.error("请求日志生成主键失败", e);
                    return true;
                }
            }
            request.setAttribute(CONTEXT, new RequestContext(record, database, async, System.nanoTime()));
        }
        return true;
    }

    /**
     * 合并路径规则、方法注解和数据库日志开关，确定本次请求的输出方式。
     *
     * @param rule 请求命中的首条路径规则，未命中时为空映射
     * @param annotation 方法上的日志注解，可为空
     * @return 打印、写库或关闭模式，未知值按关闭处理
     */
    private String resolveMode(Map<String, String> rule, RequestLog annotation) {
        /*
         * 仅显式启用的路径可以采集未标注的接口。
         */
        if (annotation == null && !Boolean.parseBoolean(rule.get("include-unannotated"))) {
            return "OFF";
        }
        String mode = annotation == null || annotation.writeToDb() ? "DB" : "PRINT";
        mode = rule.getOrDefault("mode", mode).toUpperCase(Locale.ROOT);
        /*
         * YAML 中未加引号的 OFF 可能被解析成布尔值。
         */
        if ("FALSE".equals(mode)) {
            mode = "OFF";
        }
        if (annotation != null && !annotation.writeToDb() && "DB".equals(mode)) {
            mode = "PRINT";
        }
        if ("DB".equals(mode) && !EjLogProperties.isDbRequestLogEnabled()) {
            mode = "OFF";
        }
        return Set.of("OFF", "PRINT", "DB").contains(mode) ? mode : "OFF";
    }

    /**
     * 按配置顺序匹配当前请求的相对路径和 HTTP 方法，先匹配到的规则优先。
     *
     * @param request 当前请求
     * @param properties 当前处理阶段读取的请求日志配置
     * @return 首条匹配的规则，没有匹配时返回空映射
     */
    private Map<String, String> matchingRule(HttpServletRequest request, EjLogProperties properties) {
        List<Map<String, String>> rules = properties.getRules();
        if (rules.isEmpty()) {
            return Collections.emptyMap();
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        for (Map<String, String> rule : rules) {
            String pattern = rule.get("path");
            String method = rule.get("method");
            if (pattern != null && PATH_MATCHER.match(pattern, path)
                    && (StrUtil.isBlank(method) || method.equalsIgnoreCase(request.getMethod()))) {
                return rule;
            }
        }
        return Collections.emptyMap();
    }

    @Override
    public void afterAsyncDispatch(HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        Object value = request.getAttribute(CONTEXT);
        if (value instanceof RequestContext context) {
            DbLog.append(context.record());
        }
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        Object value = request.getAttribute(CONTEXT);
        if (value instanceof RequestContext context) {
            // 异步重新派发可能丢失包装器，先保存本次实际读取的缓存。
            ContentCachingRequestWrapper cached = WebUtils.getNativeRequest(request, ContentCachingRequestWrapper.class);
            if (cached != null && request.getAttribute(ASYNC_BODY) == null) {
                request.setAttribute(ASYNC_BODY, new CachedBody(cached, request.getContentLengthLong()));
            }
            DbLog.detachRequest(context.record());
        }
    }

    /**
     * 在请求所属的应用上下文中完成日志处理。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param ex 请求处理异常，正常完成时为空
     * @param handlerMethod MVC 已解析的请求处理方法
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Exception ex, HandlerMethod handlerMethod) {
        try (var scope = Easy4j.useApplicationContext(RequestContextUtils.findWebApplicationContext(request))) {
            completeRequest(request, response, ex);
        }
    }

    /**
     * 完成请求日志快照，并按写入模式选择输出日志、提交批量写入或执行异步数据库写入。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param ex 请求处理异常，正常完成时为空
     */
    private void completeRequest(HttpServletRequest request, HttpServletResponse response, Exception ex) {
        Object value = request.getAttribute(CONTEXT);
        if (!(value instanceof RequestContext context)) {
            return;
        }
        /*
         * 先移除标记，避免异步派发重复完成同一条日志。
         * 完成时重新读取配置，参数上限和异步采样都能感知请求执行期间的刷新。
         */
        request.removeAttribute(CONTEXT);
        EjLogProperties properties = null;
        try {
            properties = EjLogProperties.current();
            String collected = collectParameters(request, response, properties.getMaxParameterBytes());
            String extra = context.record().getParams();
            context.record().setParams(StrUtil.isBlank(extra) ? collected : collected + "\n" + extra);
        } catch (Exception e) {
            log.warn("请求日志参数采集失败", e);
        } finally {
            request.removeAttribute(ASYNC_BODY);
        }
        SysLogRecord snapshot = DbLog.finishRequest(context.record(), ex,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - context.started()));
        Object businessCode = request.getAttribute(CommonResponseBodyAdvice.BUSINESS_CODE_ATTRIBUTE);
        if (response.getStatus() >= 400 || (businessCode != null
                && !String.valueOf(SysConstant.SUCCESS_CODE).equals(businessCode.toString()))) {
            snapshot.setStatus("0");
        }
        if (context.database()) {
            if (context.async()) {
                /*
                 * 参数采集阶段若因配置绑定失败而跳过，仍按原有流程在异步采样前重试。
                 */
                if (properties == null) {
                    properties = EjLogProperties.current();
                }
                double rate = samplingRate(matchingRule(request, properties), properties);
                long slowMillis = properties.getSlowMillis();
                long elapsed = Long.parseLong(snapshot.getProcessTime());
                /*
                 * 异常和慢请求始终保留，普通成功请求按比例采样。
                 */
                if (shouldSampleOut(snapshot, elapsed, slowMillis, rate, ThreadLocalRandom.current().nextDouble())) {
                    SAMPLED_OUT.increment();
                    return;
                }
                RequestLogBatchWriter writer = Easy4j.currentApplicationContext().getBean(RequestLogBatchWriter.class);
                if (!writer.submit(snapshot)) {
                    log.warn("请求日志队列已满或正在关闭，丢弃日志 id={}", snapshot.getId());
                }
                return;
            }
            try {
                /*
                 * 异步执行时线程会改变，提交前记录所属应用，写入时重新绑定。
                 */
                var owner = Easy4j.currentApplicationContext();
                owner.getBean("requestLogExecutor", ThreadPoolTaskExecutor.class).execute(() -> {
                    try (var scope = Easy4j.useApplicationContext(owner)) {
                        DbLog.updateRequest(snapshot);
                    }
                });
                SUBMITTED.increment();
            } catch (RuntimeException e) {
                REJECTED.increment();
                log.error("请求日志提交失败，id={}", snapshot.getId(), e);
            }
        } else {
            log.info("请求日志 {}", JacksonUtil.toJson(snapshot));
        }
    }

    /**
     * 优先使用命中规则的采样比例，缺失或无法解析时沿用当前配置的默认值。
     *
     * @param rule 请求命中的路径规则，未命中时为空映射
     * @param properties 当前处理阶段的请求日志配置
     * @return 限制在 0 至 1 之间的保留比例
     */
    private double samplingRate(Map<String, String> rule, EjLogProperties properties) {
        double rate = properties.getSampleRate();
        String routeRate = rule.get("sample-rate");
        if (StrUtil.isNotBlank(routeRate)) {
            try {
                rate = Double.parseDouble(routeRate);
            } catch (NumberFormatException e) {
                log.warn("请求日志路径采样率无效：{}", routeRate);
            }
        }
        return Math.max(0, Math.min(1, rate));
    }

    /**
     * 失败和慢请求完整保留，其余成功请求按比例采样。
     */
    static boolean shouldSampleOut(SysLogRecord record, long elapsed, long slowMillis, double rate, double random) {
        return "1".equals(record.getStatus()) && elapsed < slowMillis
                && random >= Math.max(0, Math.min(1, rate));
    }

    /**
     * 采集请求参数和响应状态，隐藏敏感字段，仅处理应用已经读取的请求体。
     *
     * @param request 待记录的请求
     * @param response 对应的响应
     * @param maxParameterBytes 序列化参数的字节上限，最小为 1024
     * @return 供日志使用的 JSON，超限时仅保留摘要
     */
    private String collectParameters(HttpServletRequest request, HttpServletResponse response, int maxParameterBytes) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("method", request.getMethod());
        result.put("route", request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        result.put("httpStatus", response.getStatus());
        result.put("businessCode", request.getAttribute(CommonResponseBodyAdvice.BUSINESS_CODE_ATTRIBUTE));
        result.put("contentType", request.getContentType());
        if (request.getQueryString() != null) {
            result.put("query", mask(UriComponentsBuilder.fromUriString("/?" + request.getQueryString())
                    .build().getQueryParams()));
        }
        String contentType = Optional.ofNullable(request.getContentType()).orElse("").toLowerCase(Locale.ROOT);
        if (contentType.startsWith("application/x-www-form-urlencoded") || contentType.startsWith("multipart/form-data")) {
            result.put("form", mask(request.getParameterMap()));
            MultipartHttpServletRequest multipart = WebUtils.getNativeRequest(request, MultipartHttpServletRequest.class);
            if (multipart != null) {
                List<Map<String, Object>> files = new ArrayList<>();
                multipart.getMultiFileMap().forEach((name, values) -> {
                    for (MultipartFile file : values) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("field", name);
                        item.put("filename", file.getOriginalFilename());
                        item.put("size", file.getSize());
                        item.put("contentType", file.getContentType());
                        files.add(item);
                    }
                });
                result.put("files", files);
            }
        } else if (contentType.contains("json")) {
            ContentCachingRequestWrapper cached = WebUtils.getNativeRequest(request, ContentCachingRequestWrapper.class);
            CachedBody saved = (CachedBody) request.getAttribute(ASYNC_BODY);
            if (cached != null || saved != null) {
                byte[] body = saved != null ? saved.request().getContentAsByteArray() : cached.getContentAsByteArray();
                result.put("capturedBytes", body.length);
                result.put("contentLength", saved != null ? saved.contentLength() : request.getContentLengthLong());
                result.put("truncated", saved != null ? Boolean.TRUE.equals(saved.request().getAttribute(RequestWrapperFilter.CONTENT_TRUNCATED))
                        : Boolean.TRUE.equals(request.getAttribute(RequestWrapperFilter.CONTENT_TRUNCATED)));
                if (body.length > 0) {
                    try {
                        result.put("body", mask(JacksonUtil.getMapper().readValue(body, Object.class)));
                    } catch (Exception e) {
                        /*
                         * 不输出无法解析的原文，避免泄露敏感字段。
                         */
                        result.put("bodyStatus", "invalid-or-truncated");
                    }
                }
            }
        } else {
            result.put("contentLength", request.getContentLengthLong());
        }
        String json = JacksonUtil.toJson(result);
        int maxBytes = Math.max(1024, maxParameterBytes);
        if (json.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            /*
             * 超限时保留摘要，避免写入超过数据库字段容量或截断 JSON。
             */
            result.remove("query");
            result.remove("form");
            result.remove("body");
            result.remove("files");
            result.put("parametersTruncated", true);
            json = JacksonUtil.toJson(result);
        }
        return json;
    }

    private Object mask(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> masked = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                String name = String.valueOf(key);
                String decoded = URLDecoder.decode(name, StandardCharsets.UTF_8);
                masked.put(name, SENSITIVE.contains(decoded.toLowerCase(Locale.ROOT)) ? "***" : mask(item));
            });
            return masked;
        }
        if (value instanceof Collection<?> items) {
            return items.stream().map(this::mask).toList();
        }
        return value;
    }
}
