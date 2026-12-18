/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"), you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.rpc.utils;

import io.github.lbkones.registry.RegistryAddress;
import lombok.NonNull;

/**
 * RPC 调用目标。与服务注册共用地址解析和实例标识，保留原有的构造入口及空地址标记。
 */
public class Host extends RegistryAddress {
    public static final Host EMPTY = new Host();

    /**
     * 创建用于表示尚未选定目标的空地址。
     */
    public Host() {
    }

    /**
     * 用主机和监听端口创建 RPC 目标。
     *
     * @param ip 主机名或 IP 地址，不能为空
     * @param port 监听端口，绑定前可暂为零
     */
    public Host(String ip, int port) {
        super(ip, port);
    }

    /**
     * 解析直连目标或从注册中心发现的地址。
     *
     * @param address 可选协议前缀以及主机和端口，非空
     * @throws IllegalArgumentException 地址格式无效
     */
    public Host(String address) {
        super(address);
    }

    /**
     * 通过字符串创建 RPC 目标。
     *
     * @param address 可选协议前缀以及主机和端口，非空
     * @return 解析后的调用目标
     * @throws IllegalArgumentException 地址格式无效
     */
    public static Host of(@NonNull String address) {
        return new Host(address);
    }
}
