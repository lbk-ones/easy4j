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
package io.github.lbkones.rpc.monitor;

import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.pure.system.SysConstant;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * RPC 服务实例最新状态在关系库中的映射。每个环境的服务实例保存一条采样记录。
 * 写入端按此实体建表，资源使用率使用统一的十进制定点精度。
 */
@Getter
@Setter
@DDLTable(tableName = SysConstant.RPC_MONITOR_INSTANCE_TABLE, ifNotExists = true)
final class RpcMonitorInstanceRow {
    /**
     * 服务实例所报告的主机名称长度上限。
     */
    private static final int HOST_LENGTH = 128;
    /**
     * 节点状态枚举名称的存储长度。
     */
    private static final int STATUS_LENGTH = 16;
    /**
     * 协议展示文本的最大字符数，写入前按此长度截断。
     */
    static final int PROTOCOLS_LENGTH = 256;
    /**
     * 服务版本展示文本的最大字符数，写入前按此长度截断。
     */
    static final int VERSIONS_LENGTH = 512;
    /**
     * 用固定精度十进制保存资源占用率。
     */
    private static final String PERCENT_TYPE = "DECIMAL";

    /*
     * 为多核 CPU 百分比预留六位整数，并保留常规百分比输入的小数精度。
     */
    private static final int PERCENT_PRECISION = 24;
    private static final int PERCENT_SCALE = 18;

    /**
     * 监控环境。
     */
    @DDLField(isPrimary = true, isNotNull = true, dataLength = RpcMonitorWindowRow.ENVIRONMENT_LENGTH)
    String environment;

    /**
     * 实例导出的服务名。
     */
    @DDLField(name = "service_name", isPrimary = true, isNotNull = true, dataLength = RpcMonitorWindowRow.SERVICE_LENGTH)
    String serviceName;

    /**
     * 包含地址和启动标识的实例身份。
     */
    @DDLField(name = "instance_id", isPrimary = true, isNotNull = true, dataLength = RpcMonitorWindowRow.INSTANCE_LENGTH)
    String instanceId;

    /**
     * 实例对外地址。
     */
    @DDLField(name = "host_name", isNotNull = true, dataLength = HOST_LENGTH)
    String hostName;

    /**
     * 实例实际监听的 RPC 端口。
     */
    @DDLField(name = "rpc_port", isNotNull = true)
    Integer rpcPort;

    /**
     * 实例启动时间，单位为纪元毫秒。
     */
    @DDLField(name = "startup_at", isNotNull = true)
    Long startupAt;

    /**
     * 快照采样时间，单位为纪元毫秒。
     */
    @DDLField(name = "sampled_at", isNotNull = true)
    Long sampledAt;

    /**
     * 判断实例失联的时间，单位为纪元毫秒。
     */
    @DDLField(name = "stale_at", isNotNull = true)
    Long staleAt;

    /**
     * 采样时的实例状态。
     */
    @DDLField(name = "node_status", isNotNull = true, dataLength = STATUS_LENGTH)
    String nodeStatus;

    /**
     * 实例的有效路由权重。
     */
    @DDLField(name = "node_weight", isNotNull = true)
    Integer nodeWeight;

    /**
     * 采样时的连接数。
     */
    @DDLField(name = "connection_count", isNotNull = true)
    Integer connectionCount;

    /**
     * 宿主机 CPU 使用百分比。
     */
    @DDLField(name = "cpu_percent", dataType = PERCENT_TYPE, dataLength = PERCENT_PRECISION,
            dataDecimal = PERCENT_SCALE, isNotNull = true)
    BigDecimal cpuPercent;

    /**
     * JVM CPU 使用百分比。
     */
    @DDLField(name = "jvm_cpu_percent", dataType = PERCENT_TYPE, dataLength = PERCENT_PRECISION,
            dataDecimal = PERCENT_SCALE, isNotNull = true)
    BigDecimal jvmCpuPercent;

    /**
     * 宿主机内存使用百分比。
     */
    @DDLField(name = "memory_percent", dataType = PERCENT_TYPE, dataLength = PERCENT_PRECISION,
            dataDecimal = PERCENT_SCALE, isNotNull = true)
    BigDecimal memoryPercent;

    /**
     * JVM 内存使用百分比。
     */
    @DDLField(name = "jvm_memory_percent", dataType = PERCENT_TYPE, dataLength = PERCENT_PRECISION,
            dataDecimal = PERCENT_SCALE, isNotNull = true)
    BigDecimal jvmMemoryPercent;

    /**
     * 磁盘使用百分比。
     */
    @DDLField(name = "disk_percent", dataType = PERCENT_TYPE, dataLength = PERCENT_PRECISION,
            dataDecimal = PERCENT_SCALE, isNotNull = true)
    BigDecimal diskPercent;

    /**
     * 协议列表的显示文本。
     */
    @DDLField(isNotNull = true, dataLength = PROTOCOLS_LENGTH)
    String protocols;

    /**
     * 导出版本的显示文本。
     */
    @DDLField(name = "service_versions", isNotNull = true, dataLength = VERSIONS_LENGTH)
    String serviceVersions;
}
