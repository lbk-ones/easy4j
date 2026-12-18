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
package io.github.lbkones.base.properties;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Data;

/**
 * 保存单个动态数据源的连接和池参数，供路由数据源和 Flyway 共用。
 */
@Data
public class DataSourceProperties {
    private String url;
    private String username;
    private String password;

    /**
     * 解析动态库连接。保留非空分项优先于简写的历史规则，允许简写显式指定空密码。
     *
     * @return 不修改绑定对象的连接快照
     */
    public ConnectionString resolveConnection() {
        ConnectionString connection = ConnectionString.parse(url);
        return new ConnectionString(connection.url(),
                StrUtil.blankToDefault(username, connection.username()),
                StrUtil.blankToDefault(password, connection.password()));
    }

    /**
     * 为空会自动推断
     */
    private String driverClassName;

    private Integer initialSize;
    private Integer maxActive;
    private Integer minIdle;
    //private Integer maxIdle;
    private Long maxWait;
}