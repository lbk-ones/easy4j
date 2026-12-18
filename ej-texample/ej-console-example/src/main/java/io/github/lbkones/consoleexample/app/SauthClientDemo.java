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

import io.github.lbkones.sauth.annotations.HasPermission;
import io.github.lbkones.sauth.core.Easy4jAuth;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 业务端通过原有权限注解和身份门面消费远端认证结果，无需访问认证数据库。
 */
@Profile("sauth-demo & sauth-client")
@RestController
public class SauthClientDemo {

    /**
     * 使用服务端核验后的租户及账号验证业务请求。
     *
     * @return 当前请求的租户与登录名，不包含令牌
     */
    @GetMapping("/example/sauth/orders")
    @HasPermission("order:read")
    public List<String> orders() {
        var user = Easy4jAuth.getOnlineUser().getUser();
        return List.of(String.valueOf(user.getTenantId()), user.getUsername());
    }
}
