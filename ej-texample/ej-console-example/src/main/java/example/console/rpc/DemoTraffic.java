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
package example.console.rpc;

import easy4j.infra.quartz.Easy4jQzJob;
import easy4j.infra.rpc.client.RpcUrlClient;
import io.github.lbkones.pure.time.DatePattern;
import io.github.lbkones.pure.time.DateUtil;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.Callable;

/**
 * 周期性通过真实 RPC 客户端请求当前应用的三个演示服务。
 * 仅在示例模块中运行，调度任务随 Spring 容器关闭。
 */
@Component
@org.springframework.context.annotation.Profile("!sauth-demo")
@Slf4j
public class DemoTraffic {
    private static final Logger LOG = LoggerFactory.getLogger(DemoTraffic.class);
    private final int port;
    private OrderDemoApi orders;
    private InventoryDemoApi inventory;
    private PaymentDemoApi payments;
    private int sequence;

    /**
     * 保存演示 RPC 端口。代理在监听完成后的第一次调度中创建。
     *
     * @param port 当前应用用于真实网络调用的固定监听端口
     */
    DemoTraffic(@Value("${easy4j.rpc.server.port}") int port) {
        this.port = port;
    }

    /**
     * 生成 Easy4j 和 HTTP 流量。每个请求独立处理异常，以便同时观察另外两条曲线。
     */
    @Easy4jQzJob(name = "test-rpc", group = "test-group", fixedRate = 500, printLog = false)
    public void send(JobExecutionContext context) {
        //log.info("触发--->{}", DateUtil.format(context.getFireTime(), DatePattern.NORM_DATETIME_MS_PATTERN));
        if (orders == null) {
            orders = RpcUrlClient.createProxy(OrderDemoApi.class, "easy4j://127.0.0.1:" + port + "?service=order-demo");
            inventory = RpcUrlClient.createProxy(InventoryDemoApi.class, "easy4j://127.0.0.1:" + port
                    + "?service=inventory-demo&timeoutMillis=220");
            payments = RpcUrlClient.createProxy(PaymentDemoApi.class, "http://127.0.0.1:" + port + "/rpc?service=payment-demo");
        }
        int id = ++sequence;
        invoke(() -> orders.status(id));
        invoke(() -> inventory.available(id));
        invoke(() -> payments.check(id));
    }

    /**
     * 调用一个演示服务，预期失败由 RPC 指标记录并在调试日志中保留简要信息。
     *
     * @param call 需要发起的远程请求
     */
    private void invoke(Callable<?> call) {
        try {
            call.call();
        } catch (Exception e) {
            LOG.debug("演示 RPC 调用失败 {}", e.getMessage());
        }
    }
}
