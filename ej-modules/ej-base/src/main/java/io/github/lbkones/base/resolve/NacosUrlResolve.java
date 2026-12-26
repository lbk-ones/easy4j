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
package io.github.lbkones.base.resolve;


import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SysConstant;

/**
 * 将通用 Nacos 简写展开为 Spring Cloud 客户端配置。
 */
public class NacosUrlResolve extends ObjectStringAbstractResolve {

    /**
     * 写入不含凭据的地址和分别提供的用户名、密码。
     *
     * @param properties 接收映射的配置载体
     * @param p 必填的 Nacos 连接简写
     * @return 原配置载体
     * @throws IllegalArgumentException 地址为空
     */
    @Override
    public Object handler(Object properties, String p) {
        ConnectionString connection = parseConnection(SysConstant.EASY4J_SCA_NACOS_URL, p);
        if (StrUtil.isBlank(connection.url())) {
            throw new StartupFailure.InvalidArgument("Nacos 连接地址不能为空。",
                    "请在 " + SysConstant.EASY4J_SCA_NACOS_URL + " 中填写 Nacos 服务地址和端口。");
        }
        setSpringProperty(properties, SysConstant.EASY4J_SCA_NACOS_URL, connection.url());
        setSpringProperty(properties, SysConstant.EASY4J_SCA_NACOS_USERNAME, connection.username());
        setSpringProperty(properties, SysConstant.EASY4J_SCA_NACOS_PASSWORD, connection.password());
        return properties;
    }
}
