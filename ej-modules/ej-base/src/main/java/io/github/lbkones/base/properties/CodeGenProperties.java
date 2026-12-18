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

@Data
public class CodeGenProperties {
    /**
     * 是否启用代码生成页面
     */
    @SpringVs(desc = "是否启用代码生成页面")
    public boolean enable = true;
    /**
     * 是否启用代码生成页面鉴权
     */
    @SpringVs(desc = "是否启用代码生成页面鉴权")
    private boolean enableBasicAuth;
    /**
     * 用户名
     */
    @SpringVs(desc = "用户名")
    private String username;
    /**
     * 密码
     */
    @SpringVs(desc = "密码")
    private String password;
    /**
     * 是否跨域
     */
    @SpringVs(desc = "是否跨域")
    private boolean enableCrossOrigin;

}
