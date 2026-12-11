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
package io.github.lbkones.encryption.advice;

import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.encryption.annotation.NoEncrypt;
import io.github.lbkones.encryption.config.EncryptionProperties;
import io.github.lbkones.encryption.provider.EncryptionProvider;
import io.github.lbkones.encryption.provider.EncryptionProviderFactory;
import io.github.lbkones.encryption.util.EncryptionUtil;
import io.github.lbkones.encryption.util.MaskingUtil;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.lang.NonNull;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.List;

/**
 * 响应加密和字段脱敏 Advice
 */
@RestControllerAdvice
public class EncryptionResponseBodyAdvice implements ResponseBodyAdvice<Object> {

    private final EncryptionProperties encryptionProperties;

    public EncryptionResponseBodyAdvice(EncryptionProperties encryptionProperties) {
        this.encryptionProperties = encryptionProperties;
    }

    @Override
    public boolean supports(@NonNull MethodParameter returnType, @NonNull Class<? extends HttpMessageConverter<?>> converterType) {
        if (!encryptionProperties.isEnabled()) {
            return false;
        }

        // 检查是否标记了 @NoEncrypt
        NoEncrypt methodAnnotation = returnType.getMethodAnnotation(NoEncrypt.class);
        if (methodAnnotation != null) {
            return false;
        }
        Class<?> containingClass = returnType.getContainingClass();
        // 查看是否跳过
        String skipList = encryptionProperties.getSkipList();
        List<String> split = StrUtil.splitFields(skipList, SP.COMMA);
        String name = containingClass.getName();
        for (String s : split) {
            if(StrUtil.startWith(name,s)){
                return false;
            }
        }
        NoEncrypt classAnnotation = containingClass.getAnnotation(NoEncrypt.class);
        return classAnnotation == null;
    }

    @Override
    public Object beforeBodyWrite(Object body, @NonNull MethodParameter returnType, @NonNull MediaType selectedContentType,
                                  @NonNull Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  @NonNull ServerHttpRequest request, @NonNull ServerHttpResponse response) {
        if (body == null) {
            return null;
        }

        // 获取加密提供者
        EncryptionProvider provider = EncryptionProviderFactory.get(encryptionProperties.getEncryptionType());
        if (provider == null || !encryptionProperties.isEnabled()) {
            return body;
        }

        // 先进行字段脱敏
        body = MaskingUtil.maskFields(body);

        // 如果禁用了 接口加解密 那么只保留响应字段脱敏功能
        if (encryptionProperties.isDisabledApiEnc()) {
            return body;
        }

        // 然后进行加密
        return EncryptionUtil.encryptObject(body, provider, false);
    }
}
