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

import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import io.github.lbkones.sauth.controller.IdentityController;
import io.github.lbkones.sauth.core.SecurityService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 独立双进程演示只扫描认证契约，避免引入库存压测任务。客户端配置禁用服务监听。
 */
@Profile("sauth-demo & (sauth-rpc | sauth-client)")
@Configuration(proxyBeanMethods = false)
@EnableEasy4jRpc(basePackage = "io.github.lbkones.consoleexample.identity")
public class SauthRpcConfig {

    /**
     * 演示业务端自行开放登录入口时复用认证控制器，业务鉴权仍由远端执行。
     * 一般客户端只需要转发令牌，不必额外开放这三个接口。
     *
     * @param security 已配置为使用 ej-rpc 的客户端认证入口
     * @return 示例专用的登录、当前身份与退出接口
     */
    @Bean
    @Profile("sauth-client")
    public IdentityController demoClientIdentity(SecurityService security) {
        return new IdentityController(security);
    }
}
