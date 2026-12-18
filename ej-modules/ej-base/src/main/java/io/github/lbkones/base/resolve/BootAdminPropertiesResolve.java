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


import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SysConstant;

/**
 * 处理SpringBootAdmin 的配置
 * 本地启动加载配置
 * 远程配置获取启动
 */
public class BootAdminPropertiesResolve extends ObjectStringAbstractResolve {

    /**
     * 创建不持有连接状态的配置转换器。
     *
     * @return 可供引导或模块初始化调用的转换器
     */
    public static BootAdminPropertiesResolve get() {
        return new BootAdminPropertiesResolve();
    }

    /**
     * 配置管理客户端的地址和可选认证信息，保留原有超时和主机选择。
     *
     * @param t 待写入的 Spring 配置
     * @param url 管理端连接简写，空白时跳过
     * @return 原配置载体
     */
    @Override
    public Object handler(Object t, String url) {
        if (StrUtil.isNotBlank(url)) {
            ConnectionString connection = ConnectionString.parse(url);
            setSpringProperty(t, SysConstant.SPRING_BOOT_ADMIN_ENABLE, "true");
            setSpringProperty(t, SysConstant.SPRING_BOOT_ADMIN_URL, connection.url());
            setSpringProperty(t, SysConstant.SPRING_BOOT_ADMIN_USERNAME, connection.username());
            setSpringProperty(t, SysConstant.SPRING_BOOT_ADMIN_PASSWORD, connection.password());
            setSpringProperty(t, SysConstant.SPRING_BOOT_ADMIN_HOST_TYPE, "ip");
            setSpringProperty(t, SysConstant.SPRING_BOOT_ADMIN_CONNECTION_TIMEOUT, "5000");
            setSpringProperty(t, SysConstant.SPRING_BOOT_ADMIN_READ_TIMEOUT, "5000");
        }

        return t;

    }


}
