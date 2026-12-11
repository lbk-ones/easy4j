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
package example.console;

import easy4j.infra.base.starter.Easy4JStarter;
import easy4j.infra.log.operate.EnableEasy4jOperateLog;
import easy4j.infra.quartz.EnableEasy4jQzJobs;
import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import easy4j.module.mybatisplus.codegen.servlet.EnableCodeGen;
import org.springframework.boot.SpringApplication;

/**
 * 控制台功能的独立示例入口。
 */
@Easy4JStarter(serverPort = 9088, serverName = "console-example")
@EnableEasy4jOperateLog
@EnableCodeGen
@EnableEasy4jQzJobs
@EnableEasy4jRpc
public class ConsoleExampleApplication {
    /**
     * 启动示例，按激活的 Spring Profile 装配演示功能。
     *
     * @param args 可覆盖示例端口、数据源和 Redis 地址的启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(ConsoleExampleApplication.class, args);
    }
}
