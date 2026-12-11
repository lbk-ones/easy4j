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
package example.rpc;

import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 启动控制台及 RPC 演示，同时运行订单、库存和支付服务并周期性发起网络调用。
 */
@SpringBootApplication
@EnableEasy4jRpc(basePackage = "example.rpc")
@EnableScheduling
public class RpcMonitorExampleApplication {
    /**
     * 启动完整演示应用，命令行参数可覆盖示例端口和监控配置。
     *
     * @param args Spring Boot 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(RpcMonitorExampleApplication.class, args);
    }
}
