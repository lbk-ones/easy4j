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
package io.github.lbkones.encryption.filter;

import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.lbkones.encryption.annotation.NoEncrypt;
import io.github.lbkones.encryption.config.EncryptionProperties;
import io.github.lbkones.encryption.model.EncryptedRequest;
import io.github.lbkones.encryption.provider.EncryptionProvider;
import io.github.lbkones.encryption.provider.EncryptionProviderFactory;
import io.github.lbkones.encryption.util.EncryptionJson;
import io.github.lbkones.pure.net.ReplacedBodyRequestWrapper;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * 请求参数解密过滤器
 */
public class DecryptionFilter implements Filter {

    private final EncryptionProperties encryptionProperties;
    private final RequestMappingHandlerMapping requestMappingHandlerMapping;
    private final ObjectMapper objectMapper = EncryptionJson.getMapper();

    public DecryptionFilter(EncryptionProperties encryptionProperties,
                          RequestMappingHandlerMapping requestMappingHandlerMapping) {
        this.encryptionProperties = encryptionProperties;
        this.requestMappingHandlerMapping = requestMappingHandlerMapping;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        if (!encryptionProperties.isEnabled() || encryptionProperties.isDisabledApiEnc() || !(request instanceof HttpServletRequest httpRequest)) {
            chain.doFilter(request, response);
            return;
        }

        // 检查是否需要解密
        if (!needsDecryption(httpRequest)) {
            chain.doFilter(request, response);
            return;
        }

        ServletRequest downstreamRequest = request;
        try {
            // 读取请求体
            String requestBody = ReplacedBodyRequestWrapper.readRequestBody(httpRequest);

            if (!requestBody.isEmpty()) {
                // 仅包装读取、解密和构造请求的异常。
                String decryptedBody = decryptRequestBody(requestBody);
                downstreamRequest = wrapRequest(httpRequest, decryptedBody);
            }
        } catch (Exception e) {
            throw new ServletException("Decryption failed", e);
        }
        // 后续过滤器和业务代码的异常应保留原有类型和堆栈。
        chain.doFilter(downstreamRequest, response);
    }

    /**
     * 检查是否需要解密
     */
    private boolean needsDecryption(HttpServletRequest request) {
        try {

            String contentType = request.getContentType();
            if(!StrUtil.contains(contentType,MediaType.APPLICATION_JSON_VALUE)){
                return false;
            }
            Object handler = Objects.requireNonNull(requestMappingHandlerMapping.getHandler(request)).getHandler();
            if (handler instanceof HandlerMethod handlerMethod) {

                // 检查方法上的 @NoEncrypt
                NoEncrypt methodAnnotation = handlerMethod.getMethodAnnotation(NoEncrypt.class);
                if (methodAnnotation != null) {
                    return false;
                }
                Class<?> beanType = handlerMethod.getBeanType();
                String skipList = encryptionProperties.getSkipList();
                List<String> split = StrUtil.splitFields(skipList, SP.COMMA);
                String name = beanType.getName();
                for (String s : split) {
                    if(StrUtil.startWith(name,s)){
                        return false;
                    }
                }

                // 检查类上的 @NoEncrypt
                NoEncrypt classAnnotation = beanType.getAnnotation(NoEncrypt.class);
                return classAnnotation == null;
            }
            return true;
        } catch (Exception e) {
            // 如果获取 handler 失败，就不解密了
            return false;
        }
    }

    /**
     * 解密请求体
     */
    private String decryptRequestBody(String encryptedData) throws Exception {
        EncryptionProvider provider = EncryptionProviderFactory.get(encryptionProperties.getEncryptionType());
        if (provider == null) {
            throw new RuntimeException("Encryption provider not found: " + encryptionProperties.getEncryptionType());
        }

        // 解析加密的请求
        EncryptedRequest encryptedRequest = objectMapper.readValue(encryptedData, EncryptedRequest.class);

        // 解密数据
        return provider.decrypt(encryptedRequest.getData());
    }

    /**
     * 包装请求
     */
    private HttpServletRequest wrapRequest(HttpServletRequest request, String decryptedBody) {
        return new ReplacedBodyRequestWrapper(request,decryptedBody);
    }
}
