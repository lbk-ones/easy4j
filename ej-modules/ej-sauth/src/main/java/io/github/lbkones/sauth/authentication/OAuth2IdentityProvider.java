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
package io.github.lbkones.sauth.authentication;

import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;

/**
 * 资源服务器扩展点。应用可以注入单例实现，完成第三方访问令牌验证和本地用户映射。
 * 实现必须可并发调用，每次返回独立的身份对象。
 */
@FunctionalInterface
public interface OAuth2IdentityProvider {
    /**
     * 校验令牌的发行方、有效性、受众和所需作用域，解析对应的本地身份。
     * 返回身份带有租户编号时，内置 RBAC 只允许访问该租户。
     *
     * @param token 已去除 Bearer 前缀的非空访问令牌
     * @return 可信的本地身份，校验失败时可返回空值
     */
    ISecurityEasy4jUser authenticate(String token);
}
