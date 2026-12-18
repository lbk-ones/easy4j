package io.github.lbkones.scgateway;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.handler.ExceptionHandlingWebHandler;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过真实 WebFlux 异常处理链核对网关错误响应。所有请求在内存中执行，不访问上游服务。
 */
class GatewayResponseTest {

    /**
     * 路由未匹配和上游失败沿用 HTTP 200 与业务错误码，响应不能包含内部地址和堆栈。
     */
    @Test
    void preservesGatewayEnvelopeWithoutExposingFailureDetails() {
        for (HttpStatus status : List.of(HttpStatus.NOT_FOUND, HttpStatus.INTERNAL_SERVER_ERROR)) {
            RuntimeException failure = status == HttpStatus.NOT_FOUND
                    ? new ResponseStatusException(status, "internal-route")
                    : new IllegalStateException("internal-upstream");
            var handler = new ExceptionHandlingWebHandler(exchange -> Mono.error(failure),
                    List.of(new Config().globalFluxExceptionHandler()));
            WebTestClient.bindToWebHandler(handler).build().get().uri("/missing").exchange()
                    .expectStatus().isOk()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                    .expectBody()
                    .jsonPath("$.code").isEqualTo(BusCode.A00061)
                    .jsonPath("$.message").isEqualTo(status.toString())
                    .jsonPath("$.data").isEmpty()
                    .jsonPath("$.errorInfo").isEmpty();
        }
    }

    /**
     * 公开的业务提示仍按原文写入消息字段，不丢失中文和特殊字符。
     */
    @Test
    void retainsBusinessMessage() {
        var handler = new ExceptionHandlingWebHandler(exchange -> Mono.error(new EasyException("订单不可用")),
                List.of(new Config().globalFluxExceptionHandler()));
        WebTestClient.bindToWebHandler(handler).build().get().uri("/order").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo(BusCode.A00061)
                .jsonPath("$.message").isEqualTo("订单不可用")
                .jsonPath("$.errorInfo").isEmpty();
    }

    /**
     * 已提交响应不能重写状态和正文，应让上层收到原始异常。
     */
    @Test
    void propagatesOriginalErrorAfterResponseCommit() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/stream"));
        var failure = new IllegalStateException("stream ended");
        exchange.getResponse().setComplete().block(Duration.ofSeconds(2));
        assertThatThrownBy(() -> new Config().globalFluxExceptionHandler().handle(exchange, failure)
                .block(Duration.ofSeconds(2))).isSameAs(failure);
    }
}
