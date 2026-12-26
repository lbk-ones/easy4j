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
import io.github.lbkones.pure.system.SysConstant;

/**
 * 将主库和 H2 的简写映射到 Spring 数据源，连接池按原有装配流程读取结果。
 */
public class DataSourceUrlResolve extends ObjectStringAbstractResolve {

    /**
     * 按提供的字段写入地址和凭据。显式空密码在引导映射和模块属性中都要保留。
     *
     * @param properties 接收 Spring 属性的 Map 或 Properties
     * @param p 可为空的 JDBC 连接简写
     * @return 原配置载体
     * @throws IllegalArgumentException 连接简写缺少 JDBC 地址
     */
    @Override
    public Object handler(Object properties, String p) {
        ConnectionString connection = parseConnection(SysConstant.DB_URL_STR_NEW, p);
        setSpringProperty(properties, SysConstant.DB_URL_STR, connection.url());
        setSpringProperty(properties, SysConstant.DB_USER_NAME, connection.username());
        setSpringProperty(properties, SysConstant.DB_USER_PASSWORD, connection.password());
        return properties;
    }


}
