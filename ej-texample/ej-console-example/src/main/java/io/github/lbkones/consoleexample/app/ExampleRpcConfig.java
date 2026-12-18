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
package io.github.lbkones.consoleexample.app;

import io.github.lbkones.schedule.EnableEasy4jSchedule;
import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 原控制台演示使用 RPC 监听器，独立权限演示只需要本地数据库。
 */
@Configuration(proxyBeanMethods = false)
@Profile("!sauth-demo")
@EnableEasy4jSchedule
@EnableEasy4jRpc
public class ExampleRpcConfig {
}
