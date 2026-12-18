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
package io.github.lbkones.cloud.openfeign;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * 记录同步调用的耗时。仅在调试模式读取方法与主机，避免在日志中打印令牌、参数或正文。
 * 拦截器不缓存请求状态，可供同一客户端的并发请求共享。
 *
 * @author bokun.li
 */
final class RestClientLoggingRequestInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RestClientLoggingRequestInterceptor.class);

    /**
     * 原样传递请求和响应，异常时也记录等待响应头所用的时间。
     *
     * @param request 当前请求
     * @param body 已编码的请求体
     * @param execution 后续拦截器及底层传输
     * @return 由 RestClient 读取并释放的上游响应
     * @throws IOException 底层传输失败
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body,
                                        ClientHttpRequestExecution execution) throws IOException {
        if (!log.isDebugEnabled()) {
            return execution.execute(request, body);
        }
        long start = System.nanoTime();
        try {
            return execution.execute(request, body);
        } finally {
            log.debug("HTTP {} {} took {} ms", request.getMethod(), request.getURI().getHost(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
    }
}
