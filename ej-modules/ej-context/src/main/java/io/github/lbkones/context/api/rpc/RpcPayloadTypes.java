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
package io.github.lbkones.context.api.rpc;

import java.util.Set;

/**
 * 供内置模块通过 Java SPI 显式声明 RPC 契约的传输类型。
 * 序列化器首次初始化时读取双方共同依赖的声明，不依赖业务包扫描或文件系统目录。
 */
public interface RpcPayloadTypes {
    /**
     * 仅列出协议实际需要的具体类型，不包含服务实现类或持久化实体。
     *
     * @return 非空的传输类型集合
     */
    Set<Class<?>> types();
}
