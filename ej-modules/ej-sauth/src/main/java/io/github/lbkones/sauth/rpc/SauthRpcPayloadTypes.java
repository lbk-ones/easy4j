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
package io.github.lbkones.sauth.rpc;

import io.github.lbkones.context.api.rpc.RpcPayloadTypes;
import io.github.lbkones.sauth.domain.SecurityAuthority;

import java.util.Set;

/**
 * 为双方显式登记认证返回值和权限元素，支持从可执行 JAR 启动的 Kryo 调用。
 */
public final class SauthRpcPayloadTypes implements RpcPayloadTypes {

    /**
     * 只允许契约中实际使用的两种结构，账户和会话实体不参与传输。
     *
     * @return 认证快照和授权项类型
     */
    @Override
    public Set<Class<?>> types() {
        return Set.of(SauthRpc.Identity.class, SecurityAuthority.class);
    }
}
