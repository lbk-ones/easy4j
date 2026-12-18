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

/**
 * RPC 监控窗口在关系库中的映射。原始计数和汇总行使用同一表，按层级区分。
 * 由写入端创建和映射实体，字段名、长度和复合键沿用已部署监控表。
 */
@Getter
@Setter
@DDLTable(tableName = SysConstant.RPC_MONITOR_WINDOW_TABLE, ifNotExists = true)
final class RpcMonitorWindowRow {
    /**
     * 采集环境字段长度，窗口行和实例行共用。
     */
    static final int ENVIRONMENT_LENGTH = 64;
    /**
     * 采集进程使用标准 UUID 文本。
     */
    private static final int REPORTER_LENGTH = 36;
    /**
     * 服务维度在采集和建表时使用一致的最大长度。
     */
    static final int SERVICE_LENGTH = 160;
    /**
     * 实例维度在采集和建表时使用一致的最大长度。
     */
    static final int INSTANCE_LENGTH = 128;
    /**
     * 观测类型名称的存储长度。
     */
    private static final int KIND_LENGTH = 20;

    /**
     * 监控环境。
     */
    @DDLField(isPrimary = true, isNotNull = true, dataLength = ENVIRONMENT_LENGTH)
    String environment;

    /**
     * 原始、分钟和五分钟窗口层级。
     */
    @DDLField(isPrimary = true, isNotNull = true)
    Integer tier;

    /**
     * 窗口开始时间，单位为纪元毫秒。
     */
    @DDLField(name = "start_at", isPrimary = true, isNotNull = true)
    Long startAt;

    /**
     * 采集进程标识。
     */
    @DDLField(isPrimary = true, isNotNull = true, dataLength = REPORTER_LENGTH)
    String reporter;

    /**
     * 调用目标的服务名。
     */
    @DDLField(name = "service_name", isPrimary = true, isNotNull = true, dataLength = SERVICE_LENGTH)
    String serviceName;

    /**
     * 调用观测实例标识。
     */
    @DDLField(name = "instance_id", isPrimary = true, isNotNull = true, dataLength = INSTANCE_LENGTH)
    String instanceId;

    /**
     * 调用观测口径。
     */
    @DDLField(isPrimary = true, isNotNull = true, dataLength = KIND_LENGTH)
    String kind;

    /**
     * 完成事件数。
     */
    @DDLField(name = "call_count", isNotNull = true)
    Long callCount;

    /**
     * 成功事件数。
     */
    @DDLField(name = "ok_count", isNotNull = true)
    Long okCount;

    /**
     * 有效耗时样本数。
     */
    @DDLField(name = "duration_count", isNotNull = true)
    Long durationCount;

    /**
     * 有效样本的累计耗时，单位为纳秒。
     */
    @DDLField(name = "duration_nanos", isNotNull = true)
    Long durationNanos;

    /**
     * 等待响应超时事件数。
     */
    @DDLField(name = "timeout_count", isNotNull = true)
    Long timeoutCount;

    /**
     * 确认未发出的事件数。
     */
    @DDLField(name = "not_sent_count", isNotNull = true)
    Long notSentCount;

    /**
     * 结果未知的事件数。
     */
    @DDLField(name = "unknown_count", isNotNull = true)
    Long unknownCount;

    /**
     * 无可用节点的事件数。
     */
    @DDLField(name = "no_provider_count", isNotNull = true)
    Long noProviderCount;

    /**
     * 执行拒绝事件数。
     */
    @DDLField(name = "rejected_count", isNotNull = true)
    Long rejectedCount;

    /**
     * 解码失败事件数。
     */
    @DDLField(name = "decode_count", isNotNull = true)
    Long decodeCount;

    /**
     * 响应写入失败事件数。
     */
    @DDLField(name = "write_error_count", isNotNull = true)
    Long writeErrorCount;

    /**
     * 将封存批次的一组计数映射到原始窗口行。
     *
     * @param environment 监控环境
     * @param reporter 采集进程标识
     * @param startAt 窗口开始时间，单位为纪元毫秒
     * @param series 服务、实例和观测口径
     * @param counters 可相加的原始计数
     * @return 可批量写入的原始窗口实体
     */
    static RpcMonitorWindowRow from(String environment, String reporter, long startAt,
                                   RpcMetricBatch.Series series, RpcMetricBatch.Counters counters) {
        RpcMonitorWindowRow row = new RpcMonitorWindowRow();
        row.environment = environment;
        row.tier = SysConstant.RPC_MONITOR_TIER_RAW;
        row.startAt = startAt;
        row.reporter = reporter;
        row.serviceName = series.service();
        row.instanceId = series.instance();
        row.kind = series.kind().name();
        row.callCount = counters.calls();
        row.okCount = counters.successes();
        row.durationCount = counters.durationSamples();
        row.durationNanos = counters.durationNanos();
        row.timeoutCount = counters.timeouts();
        row.notSentCount = counters.notSent();
        row.unknownCount = counters.unknownResults();
        row.noProviderCount = counters.noProvider();
        row.rejectedCount = counters.rejected();
        row.decodeCount = counters.decodeFailures();
        row.writeErrorCount = counters.writeFailures();
        return row;
    }

    /**
     * 将首条原始窗口行作为当前汇总的初值，并为汇总分配独立的层级和时间键。
     *
     * @param targetTier 目标层级，1 为分钟，2 为五分钟
     * @param targetStart 汇总窗口的开始时间，单位为纪元毫秒
     * @return 可继续累加原始计数的汇总行
     */
    RpcMonitorWindowRow rollup(int targetTier, long targetStart) {
        RpcMonitorWindowRow row = new RpcMonitorWindowRow();
        row.environment = environment;
        row.tier = targetTier;
        row.startAt = targetStart;
        row.reporter = reporter;
        row.serviceName = serviceName;
        row.instanceId = instanceId;
        row.kind = kind;
        row.callCount = callCount;
        row.okCount = okCount;
        row.durationCount = durationCount;
        row.durationNanos = durationNanos;
        row.timeoutCount = timeoutCount;
        row.notSentCount = notSentCount;
        row.unknownCount = unknownCount;
        row.noProviderCount = noProviderCount;
        row.rejectedCount = rejectedCount;
        row.decodeCount = decodeCount;
        row.writeErrorCount = writeErrorCount;
        return row;
    }

    /**
     * 合并同一上报者、实例、服务和口径在汇总窗口内的原始计数。
     *
     * @param other 与当前汇总匹配的原始窗口行
     */
    void add(RpcMonitorWindowRow other) {
        callCount += other.callCount;
        okCount += other.okCount;
        durationCount += other.durationCount;
        durationNanos += other.durationNanos;
        timeoutCount += other.timeoutCount;
        notSentCount += other.notSentCount;
        unknownCount += other.unknownCount;
        noProviderCount += other.noProviderCount;
        rejectedCount += other.rejectedCount;
        decodeCount += other.decodeCount;
        writeErrorCount += other.writeErrorCount;
    }
}
