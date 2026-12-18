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
package io.github.lbkones.rpcmonitor.query;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.dbaccess.dll.DDLTable;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 读取实例快照的 ORM 投影，包含页面展示字段和失联判断所需的时间。
 * 由监控查询数据源加载，资源使用率按十进制值读取，供控制台响应组装使用。
 */
@Getter
@Setter
@DDLTable(tableName = SysConstant.RPC_MONITOR_INSTANCE_TABLE)
final class RpcMonitorInstanceView {
    /**
     * 实例导出的服务名。
     */
    String serviceName;

    /**
     * 包含地址和启动标识的实例身份。
     */
    String instanceId;

    /**
     * 实例对外地址。
     */
    String hostName;

    /**
     * 实例实际监听的 RPC 端口。
     */
    Integer rpcPort;

    /**
     * 实例启动时间，单位为纪元毫秒。
     */
    Long startupAt;

    /**
     * 快照采样时间，单位为纪元毫秒。
     */
    Long sampledAt;

    /**
     * 判断实例失联的时间，单位为纪元毫秒。
     */
    Long staleAt;

    /**
     * 采样时的实例状态。
     */
    String nodeStatus;

    /**
     * 实例的有效路由权重。
     */
    Integer nodeWeight;

    /**
     * 采样时的连接数。
     */
    Integer connectionCount;

    /**
     * 宿主机 CPU 使用百分比。
     */
    BigDecimal cpuPercent;

    /**
     * JVM CPU 使用百分比。
     */
    BigDecimal jvmCpuPercent;

    /**
     * 宿主机内存使用百分比。
     */
    BigDecimal memoryPercent;

    /**
     * JVM 内存使用百分比。
     */
    BigDecimal jvmMemoryPercent;

    /**
     * 磁盘使用百分比。
     */
    BigDecimal diskPercent;

    /**
     * 协议列表的显示文本。
     */
    String protocols;

    /**
     * 导出版本的显示文本。
     */
    String serviceVersions;
}
