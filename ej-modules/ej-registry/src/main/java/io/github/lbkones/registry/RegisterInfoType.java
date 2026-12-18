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
package io.github.lbkones.registry;

import io.github.lbkones.pure.text.SP;
import lombok.Getter;

/**
 * 定义 JDBC 与 Nacos 共用的服务路径。实例和治理策略分开存放，兼容已有注册记录。
 */
@Getter
public enum RegisterInfoType {
    NODE("节点信息", "/e4j/node"),
    SERVICE("服务信息", "/e4j/service");

    private final String name;
    private final String registerPath;

    /**
     * 关联路径类型与固定前缀。
     *
     * @param name 业务名称
     * @param registerPath 不带尾斜杠的根路径
     */
    RegisterInfoType(String name, String registerPath) {
        this.name = name;
        this.registerPath = registerPath;
    }

    /**
     * 生成用于订阅的服务路径或用于读写的实例完整路径。
     *
     * @param element 非空服务名称，不能包含路径分隔符
     * @param host 实例地址，传空返回服务路径
     * @return 保留原有前缀且不含协议名的注册路径
     */
    public String wrap(String element, RegistryAddress host) {
        String service = registerPath + SP.SLASH + element;
        return host == null ? service : service + SP.SLASH + host.getAddress();
    }
}
