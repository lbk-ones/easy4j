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
package io.github.lbkones.rpcexample;

import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import org.springframework.boot.SpringApplication;

/**
 * 通过 Easy4j 入口装配控制台和 RPC，并在当前应用内周期性发起订单、库存和支付调用。
 * 由启动注解管理定时任务和 Spring 上下文，监控数据保留至进程退出。
 */
@Easy4JStarter
@EnableEasy4jRpc(basePackage = "io.github.lbkones.rpcexample")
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
