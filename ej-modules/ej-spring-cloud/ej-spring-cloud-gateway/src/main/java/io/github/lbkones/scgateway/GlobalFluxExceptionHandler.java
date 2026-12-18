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

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.GateWayEasyResult;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.common.utils.json.JacksonUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.ErrorResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * 将 WebFlux 网关异常写为统一业务响应。响应写入仅限尚未提交的请求，
 * 底层异常及堆栈保留在服务端，避免把路由地址和内部调用信息返回给客户端。
 *
 * @author bokun.li
 */
@Slf4j
public class GlobalFluxExceptionHandler implements ErrorWebExceptionHandler {

    /**
     * 沿用网关外层响应状态及业务码，已提交响应由上层处理原始异常。
     *
     * @param exchange 当前网关请求与响应
     * @param ex 路由或上游调用抛出的异常
     * @return 写入完成信号，响应已提交时传递原始异常
     */
    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(ex);
        }
        /*
         * 业务异常沿用公开提示。框架异常只暴露状态，不拼接异常原因或上游地址。
         * 不设置外层状态码，保留已有客户端按 A00061 判断网关失败的协议。
         */
        String message;
        if (ex instanceof EasyException) {
            message = ex.getMessage();
        } else if (ex instanceof ErrorResponse error) {
            message = error.getStatusCode().toString();
        } else {
            message = HttpStatus.INTERNAL_SERVER_ERROR.toString();
        }
        if (ex instanceof EasyException || ex instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
            log.debug("网关请求未完成", ex);
        } else {
            log.error("网关请求处理失败", ex);
        }
        var body = GateWayEasyResult.error(BusCode.A00061, message);
        byte[] bytes = JacksonUtil.toJsonContainNull(body).getBytes(StandardCharsets.UTF_8);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().setContentLength(bytes.length);
        return response.writeWith(Mono.fromSupplier(() -> response.bufferFactory().wrap(bytes)));
    }

}
