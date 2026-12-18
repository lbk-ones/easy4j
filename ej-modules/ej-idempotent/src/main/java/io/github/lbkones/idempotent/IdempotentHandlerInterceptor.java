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
package io.github.lbkones.idempotent;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.THConstant;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentKeyGenerator;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import io.github.lbkones.webmvc.AbstractEasy4JWebMvcHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.support.RequestContextUtils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.Optional;


/**
 * 按当前应用配置执行接口幂等校验。拦截器由 SPI 共享，持锁信息随请求保存，
 * 避免不同应用或异步回调使用其他请求的存储。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Slf4j
public class IdempotentHandlerInterceptor extends AbstractEasy4JWebMvcHandler {

    public static final String IDENTIFY_KEY = "webIdempotentKeyValue";
    public static final String WEB_ANNOTATION_KEY = "webIdempotent";

    private static final String LOCK_STORAGE = IdempotentHandlerInterceptor.class.getName() + ".storage";

    /**
     * 从请求所属容器获取幂等工厂，未绑定 Web 上下文时沿用默认容器。
     *
     * @return 当前应用的幂等工厂
     */
    public IdempotentToolFactory idempotentToolFactory() {
        var application = Easy4j.currentApplicationContext();
        return application == null ? SpringUtil.getBean(IdempotentToolFactory.class)
                : application.getBean(IdempotentToolFactory.class);
    }

    /**
     * 优先采用注解指定的存储，未指定时按应用的 Redis 开关选择。
     *
     * @param annotation 注解信息
     * @return 实际使用的 Redis 或数据库存储类型
     */
    public StorageTypeEnum autoSelect(WebIdempotent annotation) {
        StorageTypeEnum storageType = annotation.storageType();
        if (storageType != StorageTypeEnum.NONE) {
            return storageType;
        }
        return Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, Boolean.class, false)
                ? StorageTypeEnum.REDIS : StorageTypeEnum.DB;
    }


    /**
     * 先确定幂等存储。禁用自动建表时跳过数据库幂等，保留 Redis 的加锁和防重。
     *
     * @param request 当前请求，成功加锁后保存释放所需的信息
     * @param response 当前响应
     * @param handler 已解析的控制器方法
     * @return 跳过校验或成功加锁时返回真
     * @throws EasyException 同一幂等键已被其他请求持有
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, HandlerMethod handler) {
        WebIdempotent annotation = handler.getMethod().getAnnotation(WebIdempotent.class);
        if (annotation == null) {
            return true;
        }
        try (var scope = Easy4j.useApplicationContext(RequestContextUtils.findWebApplicationContext(request))) {
            StorageTypeEnum storageType = autoSelect(annotation);
            /*
             * 关闭数据库幂等时应用可能没有数据源或幂等工厂，必须在查找组件和生成键之前放行。
             */
            if (storageType == StorageTypeEnum.DB && Easy4j.isDbAutoDdlDisabled(null)) {
                return true;
            }
            IdempotentToolFactory factory = idempotentToolFactory();
            Easy4jIdempotentKeyGenerator keyGenerator = factory.getKeyGenerator(annotation.keyGeneratorType());
            Easy4jIdempotentStorage storage = factory.getStorage(storageType);
            String generateKey = unionKey(annotation.globalIdempotent(), annotation.degradeGlobalIdempotent(),
                    request, keyGenerator.generate(request));
            if (StrUtil.isBlank(generateKey)) return true;
            if (!storage.acquireLock(generateKey, annotation.expireSeconds(), request)) {
                throw EasyException.wrap(BusCode.A00021, generateKey);
            }
            request.setAttribute(WEB_ANNOTATION_KEY, annotation);
            request.setAttribute(IDENTIFY_KEY, generateKey);
            request.setAttribute(LOCK_STORAGE, storage);
        }
        return true;
    }

    /**
     * 按原有摘要格式生成幂等存储键，保证不同实例能识别同一请求。
     *
     * @param v 请求键原文，可为空
     * @return 非空白原文对应的摘要，空白输入原样返回
     */
    public String md5(String v) {
        if (StrUtil.isBlank(v)) return v;
        return DigestUtil.md5().digestHex(v);
    }

    /**
     * 根据接口的防重范围组合幂等键。全局模式按请求方法和路径防重，
     * 其他模式优先采用生成器的结果，并沿用免登录和降级约定。
     *
     * @param globalIdempotent 是否对整个接口使用同一键
     * @param degradeGlobalIdempotent 缺少生成器结果时是否改用全局键
     * @param request 当前请求，提供方法、路径和访问令牌
     * @param generateKey 键生成器的结果，可为空
     * @return 最终存储键，返回空时跳过防重
     * @author bokun.li
     * @date 2025/7/8
     */
    private String unionKey(boolean globalIdempotent, boolean degradeGlobalIdempotent,
                            HttpServletRequest request, String generateKey) {
        String requestURI = request.getRequestURI();
        String method2 = request.getMethod();
        String generateKey2 = method2 + "--" + requestURI;
        generateKey2 = md5(generateKey2);
        if (globalIdempotent) {
            return generateKey2;
        }
        Easy4jContext context = Easy4j.getContext();
        Optional<Object> noLogin = context.getThreadHashValue(
                THConstant.EASY4J_IS_NO_LOGIN, THConstant.EASY4J_IS_NO_LOGIN);
        /*
         * 免登录接口不使用个人身份防重，全局模式已在读取身份前返回。
         */
        if (Boolean.TRUE.equals(noLogin.orElse(null))) {
            if (log.isDebugEnabled()) {
                log.debug("not need login so skip web idempotent {}", request.getRequestURI());
            }
            return null;
        }
        if (StrUtil.isBlank(generateKey)) {
            if (degradeGlobalIdempotent) {
                return generateKey2;
            }
            String accessToken = request.getHeader(SysConstant.X_ACCESS_TOKEN);
            if (StrUtil.isBlank(accessToken)) {
                return null;
            }
            return md5(accessToken + "--" + generateKey2);
        }
        return md5(generateKey);
    }


    /**
     * 通过加锁时的存储和原始请求释放幂等键，跳过校验和被拒绝的请求都没有释放凭据。
     *
     * @param request 保存幂等键和加锁标记的请求
     * @param response 当前响应
     * @param ex 处理请求时的异常，正常完成时为空
     * @param handler 本次请求的处理方法
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Exception ex, HandlerMethod handler) {
        if (request.getAttribute(LOCK_STORAGE) instanceof Easy4jIdempotentStorage storage
                && "1".equals(request.getAttribute(Easy4jIdempotentStorage.IS_LOCK))
                && request.getAttribute(IDENTIFY_KEY) instanceof String key) {
            request.removeAttribute(LOCK_STORAGE);
            /*
             * 先撤销完成回调资格，重复通知时不再尝试释放。Redis 在服务端校验本次请求的凭据。
             */
            storage.releaseLock(key, request);
        }
    }
}
