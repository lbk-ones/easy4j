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
package io.github.lbkones.rpc.heart;

import io.github.lbkones.rpc.enums.ServerStatus;
import lombok.Data;
import lombok.experimental.Accessors;
import java.util.List;
import java.util.Set;
import io.github.lbkones.rpc.enums.SerializableType;

/**
 * 节点心跳信息
 *
 * @since 2.0.1
 */
@Data
@Accessors(chain = true)
public class NodeHeartbeatInfo {
    /**
     * 进程ID
     */
    protected int processId;
    /**
     * 启动时间
     */
    protected long startupTime;
    /**
     * 上报时间
     */
    protected long reportTime;
    /**
     * jvm cpu利用率
     */
    protected double jvmCpuUsage;
    /**
     * 机器cpu使用率
     */
    protected double cpuUsage;
    /**
     * jvm 内存使用率
     */
    protected double jvmMemoryUsage;
    /**
     * 机器内存使用率
     */
    protected double memoryUsage;
    /**
     * 磁盘使用率
     */
    protected double diskUsage;
    /**
     * 机器状态，正常\繁忙
     */
    protected ServerStatus serverStatus;

    /**
     * 主机host
     */
    protected String host;

    /**
     * 端口
     */
    protected int port;

    /**
     * 加权
     */
    protected int weight = 1;


    /**
     * 连接数
     */
    protected int conn;

    /**
     * 服务是否被禁用
     */
    protected boolean disabled;

    /**
     * 当前节点启用的网络协议。
     */
    protected List<String> protocols;

    /**
     * 当前服务在此节点导出的版本。
     */
    protected Set<String> versions;

    /**
     * Easy4j 扩展调用帧支持的序列化方式。
     */
    protected List<SerializableType> serializations;



}
