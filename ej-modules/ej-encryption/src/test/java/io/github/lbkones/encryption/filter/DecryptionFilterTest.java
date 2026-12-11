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

import io.github.lbkones.encryption.config.EncryptionProperties;
import io.github.lbkones.encryption.provider.EncryptionProvider;
import io.github.lbkones.encryption.provider.EncryptionProviderFactory;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DecryptionFilterTest {
    private static final String PROVIDER = "decryption-filter-test";
    private DecryptionFilter filter;
    private EncryptionProvider provider;

    @BeforeEach
    void setUp() throws Exception {
        EncryptionProperties properties = new EncryptionProperties();
        properties.setEnabled(true);
        properties.setDisabledApiEnc(false);
        properties.setEncryptionType(PROVIDER);
        provider = mock(EncryptionProvider.class);
        when(provider.decrypt("ciphertext")).thenReturn("{\"name\":\"alice\"}");
        EncryptionProviderFactory.register(PROVIDER, provider);
        RequestMappingHandlerMapping mapping = mock(RequestMappingHandlerMapping.class);
        when(mapping.getHandler(any())).thenReturn(new HandlerExecutionChain(new Object()));
        filter = new DecryptionFilter(properties, mapping);
    }

    @AfterEach
    void tearDown() {
        EncryptionProviderFactory.remove(PROVIDER);
    }

    private MockHttpServletRequest request(String body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/test");
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Test
    void downstreamExceptionsKeepTheirOriginalIdentity() {
        IOException io = new IOException("连接中断");
        ServletException servlet = new ServletException("下游过滤器失败");
        IllegalStateException business = new IllegalStateException("业务失败");
        for (Exception expected : new Exception[]{io, servlet, business}) {
            FilterChain chain = (request, response) -> {
                HttpServletRequest httpRequest = (HttpServletRequest) request;
                assertEquals("{\"name\":\"alice\"}", httpRequest.getReader().readLine());
                if (expected instanceof IOException e) throw e;
                if (expected instanceof ServletException e) throw e;
                throw (IllegalStateException) expected;
            };
            Exception actual = assertThrows(expected.getClass(), () -> filter.doFilter(
                    request("{\"data\":\"ciphertext\"}"), new MockHttpServletResponse(), chain));
            assertSame(expected, actual);
        }
    }

    @Test
    void emptyBodyDoesNotWrapDownstreamException() {
        IOException expected = new IOException("空请求的下游异常");
        FilterChain chain = (request, response) -> { throw expected; };
        assertSame(expected, assertThrows(IOException.class,
                () -> filter.doFilter(request(""), new MockHttpServletResponse(), chain)));
    }

    @Test
    void decryptionFailureKeepsItsCauseAndSkipsChain() {
        IllegalArgumentException cause = new IllegalArgumentException("密文无效");
        when(provider.decrypt("invalid")).thenThrow(cause);
        FilterChain chain = mock(FilterChain.class);
        ServletException exception = assertThrows(ServletException.class,
                () -> filter.doFilter(request("{\"data\":\"invalid\"}"), new MockHttpServletResponse(), chain));
        assertEquals("Decryption failed", exception.getMessage());
        assertSame(cause, exception.getCause());
        verifyNoInteractions(chain);
    }
}
