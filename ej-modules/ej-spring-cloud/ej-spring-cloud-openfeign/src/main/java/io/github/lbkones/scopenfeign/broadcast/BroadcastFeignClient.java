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
package io.github.lbkones.scopenfeign.broadcast;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import feign.Client;
import feign.Request;
import feign.Response;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.loadbalancer.LoadBalancerUriTools;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 将一次 Feign 请求并发发送到服务的全部实例，适用于缓存更新等响应体较小的操作。
 * 实例响应在工作线程中读完或关闭，仅向调用方返回脱离连接的成功结果。客户端可并发复用，
 * 由创建方关闭工作池，不关闭外部提供的传输客户端。
 */
public class BroadcastFeignClient implements Client, AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(BroadcastFeignClient.class);
    private final Client delegate;
    private final DiscoveryClient discoveryClient;
    private final ExecutorService executor;

    /**
     * 绑定传输客户端和实例发现入口。传输客户端须能直接访问已解析的实例地址。
     *
     * @param delegate 线程安全的 HTTP 客户端
     * @param discoveryClient 用于解析服务名的发现客户端
     * @throws EasyException 任一客户端为空
     */
    public BroadcastFeignClient(Client delegate, DiscoveryClient discoveryClient) {
        CheckUtils.checkParamNotNull(delegate, "delegate");
        CheckUtils.checkParamNotNull(discoveryClient, "discoveryClient");
        this.delegate = delegate;
        this.discoveryClient = discoveryClient;
        this.executor = Easy4jThreads.newFixedThreadPool(10, "easy4j-feign-broadcast-");
    }

    /**
     * 等待每个实例完成请求，不重试整个广播。某个实例失败不影响其他实例的处理。
     *
     * @param request 原始 Feign 请求，主机名为服务名
     * @param options 各实例独立使用的调用超时与重定向选项
     * @return 首个成功读取的 2xx 响应。无实例或全部失败时返回携带原始请求的 500 响应
     * @throws IllegalArgumentException 请求地址格式错误
     * @throws EasyException 无法从地址中取得服务名
     * @throws RejectedExecutionException 客户端已经关闭，无法提交实例任务
     */
    @Override
    public Response execute(Request request, Request.Options options) {
        URI uri = URI.create(request.url());
        String service = uri.getHost();
        CheckUtils.checkParamNotNull(service, "service");
        /*
         * 实例 ID 可能为空或重复，按注册列表逐项提交。每次调用独享结果，
         * 无须跨线程修改同一张表，也不会覆盖其他请求的结果。
         */
        var success = new AtomicReference<Response>();
        var tasks = discoveryClient.getInstances(service).stream()
                .map(instance -> CompletableFuture.runAsync(
                        () -> send(instance, uri, request, options, success), executor))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(tasks).join();
        Response result = success.get();
        if (result != null) {
            return result;
        }
        return Response.builder().request(request).status(500)
                .reason("Broadcast failed for all instances").build();
    }

    /**
     * 保留原始请求的编码路径、查询参数和业务请求头。无论是否选中此响应都释放网络连接。
     *
     * @param instance 当前服务实例
     * @param uri 包含服务名的原始地址
     * @param request 待广播的请求
     * @param options 单实例的调用选项
     * @param success 当前广播的首个成功响应，只能写入一次
     */
    private void send(ServiceInstance instance, URI uri, Request request, Request.Options options,
                      AtomicReference<Response> success) {
        try {
            URI target = LoadBalancerUriTools.reconstructURI(instance, uri);
            Request outbound = Request.create(request.httpMethod(), target.toASCIIString(), request.headers(),
                    request.body(), request.charset(), request.requestTemplate());
            try (Response response = delegate.execute(outbound, options)) {
                if (response.status() < 200 || response.status() >= 300 || success.get() != null) {
                    return;
                }
                /*
                 * 不能等所有任务结束再把流交给 Feign 解码。实例多于可用连接时，
                 * 后续任务会等待当前任务持有的连接，直至超时。
                 */
                var selected = response.toBuilder().request(request);
                if (response.body() != null) {
                    try (InputStream input = response.body().asInputStream()) {
                        selected.body(input.readAllBytes());
                    }
                }
                success.compareAndSet(null, selected.build());
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Feign 广播实例请求失败，服务 {}，地址 {}，端口 {}",
                    instance.getServiceId(), instance.getHost(), instance.getPort(), e);
        }
    }

    /**
     * 停止接收新任务，允许已提交的实例调用在各自的 HTTP 超时范围内完成并归还连接。
     */
    @Override
    public void close() {
        executor.shutdown();
    }
}
