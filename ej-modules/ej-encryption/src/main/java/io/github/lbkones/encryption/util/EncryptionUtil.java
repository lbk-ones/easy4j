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
package io.github.lbkones.encryption.util;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import tools.jackson.databind.ObjectMapper;
import io.github.lbkones.encryption.annotation.NoEncrypt;
import io.github.lbkones.encryption.config.EncryptionProperties;
import io.github.lbkones.encryption.model.EncryptedRequest;
import io.github.lbkones.encryption.model.EncryptedResponse;
import io.github.lbkones.encryption.provider.EncryptionProvider;
import io.github.lbkones.encryption.provider.EncryptionProviderFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Objects;

/**
 * 加密处理工具类
 */
public class EncryptionUtil {

    private static final ObjectMapper objectMapper = JacksonUtil.getMapperWithNulls();

    /**
     * 加密对象
     *
     * @param object   要加密的对象
     * @param provider 加解密提供者
     * @param isMask   是否需要脱敏字段
     * @param <T>      泛型约束
     * @return 加密之后的对象
     */
    public static <T> EncryptedResponse encryptObject(T object, EncryptionProvider provider, boolean isMask) {
        if (object == null || provider == null) {
            return new EncryptedResponse(null);
        }

        try {
            if (isMask) {
                // 先对字段进行脱敏
                object = MaskingUtil.maskFields(object);
            }
            String json = objectMapper.writeValueAsString(object);
            String encrypted = provider.encrypt(json);
            return new EncryptedResponse(encrypted);
        } catch (Exception e) {
            throw new RuntimeException("Failed to encrypt object", e);
        }
    }

    /**
     * 解密对象
     */
    public static <T> T decryptObject(EncryptedRequest request, Class<T> targetClass, EncryptionProvider provider) {
        if (request == null || request.getData() == null || provider == null) {
            return null;
        }

        try {
            String decrypted = provider.decrypt(request.getData());
            return objectMapper.readValue(decrypted, targetClass);
        } catch (Exception e) {
            throw new RuntimeException("Failed to decrypt object", e);
        }
    }

    /**
     * 加密字符串
     */
    public static String encrypt(String plaintext, EncryptionProvider provider) {
        if (plaintext == null || provider == null) {
            return plaintext;
        }
        return provider.encrypt(plaintext);
    }

    /**
     * 解密字符串
     */
    public static String decrypt(String ciphertext, EncryptionProvider provider) {
        if (ciphertext == null || provider == null) {
            return ciphertext;
        }
        return provider.decrypt(ciphertext);
    }

    /**
     * 根据当前应用的开关先脱敏，再判断是否加密响应，同一次判断使用同一份配置。
     *
     * @param object 待处理的响应对象，可为空
     * @param request 用于查找控制器和跳过规则的请求
     * @return 按配置处理后的响应对象，输入为空时返回空
     * @throws RuntimeException 序列化或加密失败时抛出
     */
    public static Object autoEncrypt(Object object, HttpServletRequest request) {
        if (object == null) return null;
        EncryptionProperties encryptionProperties = SUtils.getEncryptProperties();
        EncryptionProvider provider = EncryptionProviderFactory.get(encryptionProperties.getEncryptionType());
        /*
         * 总开关同时控制脱敏和接口加解密。单独关闭接口加解密时，仍保留脱敏结果。
         */
        if (!encryptionProperties.isEnabled()) {
            return object;
        }
        object = MaskingUtil.maskFields(object);
        if (encryptionProperties.isDisabledApiEnc()) {
            return object;
        }
        if (needEncrypt(request, encryptionProperties) && provider != null) {
            return EncryptionUtil.encryptObject(object, provider, false);
        }
        return object;
    }

    /**
     * 独立判断请求是否应加密，在需要匹配排除包时读取最新配置。
     *
     * @param request 当前请求
     * @return 需要加密时返回真，解析处理器失败时沿用跳过规则
     */
    public static boolean needEncrypt(HttpServletRequest request) {
        return needEncrypt(request, null);
    }

    /**
     * 依次检查方法注解、包名前缀和类注解，复用调用方为本次响应读取的配置。
     *
     * @param request 当前请求
     * @param properties 已读取的加密配置，独立调用时为空
     * @return 需要加密时返回真，处理器不可用或命中排除规则时返回假
     */
    private static boolean needEncrypt(HttpServletRequest request, EncryptionProperties properties) {
        try {
            Object mappingHandlerMapping = SUtils.getBean("requestMappingHandlerMapping");
            if (mappingHandlerMapping instanceof RequestMappingHandlerMapping requestMappingHandlerMapping) {
                Object handler = Objects.requireNonNull(requestMappingHandlerMapping.getHandler(request)).getHandler();
                if (handler instanceof HandlerMethod handlerMethod) {
                    NoEncrypt methodAnnotation = handlerMethod.getMethodAnnotation(NoEncrypt.class);
                    if (methodAnnotation != null) {
                        return false;
                    }
                    if (properties == null) {
                        properties = SUtils.getEncryptProperties();
                    }
                    Class<?> beanType = handlerMethod.getBeanType();
                    String skipList = properties.getSkipList();
                    List<String> split = StrUtil.splitFields(skipList, SP.COMMA);
                    String name = beanType.getName();
                    for (String s : split) {
                        if (StrUtil.startWith(name, s)) {
                            return false;
                        }
                    }
                    NoEncrypt classAnnotation = beanType.getAnnotation(NoEncrypt.class);
                    return classAnnotation == null;
                }
                return true;
            }
            return false;

        } catch (Exception e) {
            /*
             * 沿用处理器解析失败时跳过加密的行为。
             */
            return false;
        }
    }
}
