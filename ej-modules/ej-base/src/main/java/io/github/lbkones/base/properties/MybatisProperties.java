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

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * MyBatis-Plus 的租户配置，与 ORM 模块的插件覆盖项分别绑定。
 */
@Data
public class MybatisProperties {



    /**
     * 是否开启多租户模式
     */
    private boolean multiTenantEnabled = false;

    /**
     * 多租户的字段名称
     */
    private String tenantIdFieldName = "tenant_id";

    /**
     * 单租户的时候，默认租户ID的值
     */
    private Long defaultTenantId = 1L;

    private List<String> tenantIgnoreTables = new ArrayList<>();

}
