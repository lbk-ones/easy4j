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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次后台上报的数据。调用侧与存储侧共享不可变的窗口、计数和快照。
 * 原始窗口带有采集进程标识，实例快照带有独立的实例身份，重试时沿用同一批次。
 *
 * @param environment 监控环境标识
 * @param reporter 当前采集进程的唯一身份
 * @param intervalMillis 原始窗口的长度，单位毫秒
 * @param windows 以开始时间为键的完整窗口，时间单位为纪元毫秒
 * @param snapshots 本轮采集的最新实例快照，没有提供者时为空列表
 */
public record RpcMetricBatch(String environment, String reporter, long intervalMillis,
                             Map<Long, Map<Series, Counters>> windows, List<Instance> snapshots) {
    /**
     * 创建与采集器可变状态隔离的批次，窗口顺序沿用传入顺序，允许空窗口和空快照列表。
     *
     * @param environment 监控环境标识
     * @param reporter 当前采集进程的唯一身份
     * @param intervalMillis 原始窗口的长度，单位毫秒
     * @param windows 按纪元毫秒开始时间组织的完整窗口，不可为空引用
     * @param snapshots 本轮采集的实例快照，不可为空引用
     */
    public RpcMetricBatch {
        Map<Long, Map<Series, Counters>> copy = new LinkedHashMap<>();
        windows.forEach((start, series) -> copy.put(start, Map.copyOf(series)));
        windows = Collections.unmodifiableMap(copy);
        snapshots = List.copyOf(snapshots);
    }

    /**
     * 将时间对齐到固定长度的 UTC 窗口，适用于统计和存储汇总。
     *
     * @param millis 待对齐的时间，单位为纪元毫秒
     * @param width 窗口长度，单位毫秒，必须为正数
     * @return 时间所属窗口的开始时间，单位为纪元毫秒
     */
    static long align(long millis, long width) {
        return Math.floorDiv(millis, width) * width;
    }

    /**
     * 一个窗口内用于区分统计序列的稳定维度。
     *
     * @param service 目标服务名，无法识别时由采集器填写占位名
     * @param instance 实例身份，客户端事件使用当前采集进程的身份
     * @param kind 调用口径，区分逻辑调用、发送和传输事件
     */
    public record Series(String service, String instance, RpcObserver.Kind kind) {}

    /**
     * 保留可相加的原始计数和耗时，供不同时间粒度的存储实现合并。
     *
     * @param calls 完成事件总数
     * @param successes 成功事件数
     * @param durationSamples 有效耗时样本数
     * @param durationNanos 有效耗时样本总和，单位纳秒
     * @param timeouts 等待响应超时事件数
     * @param notSent 确认未发送的事件数
     * @param unknownResults 执行结果未知的事件数
     * @param noProvider 无可用节点的事件数
     * @param rejected 执行拒绝的事件数
     * @param decodeFailures 解码失败的事件数
     * @param writeFailures 响应写入失败的事件数
     */
    public record Counters(long calls, long successes, long durationSamples, long durationNanos, long timeouts,
                           long notSent, long unknownResults, long noProvider, long rejected,
                           long decodeFailures, long writeFailures) {}

    /**
     * 单个已导出服务在一个监听实例上的当前状态。
     *
     * @param serviceName 已导出的服务名
     * @param instanceId 包含地址和启动标识的实例身份
     * @param hostName 实例地址
     * @param port 实际监听的 RPC 端口
     * @param startupAt 启动时间，单位为纪元毫秒
     * @param sampledAt 采集时间，单位为纪元毫秒
     * @param staleAt 判断失联的时间边界，单位为纪元毫秒
     * @param status 实例自身状态或治理禁用状态
     * @param weight 实例的有效路由权重
     * @param connections 当前连接数
     * @param cpu 宿主机 CPU 使用百分比
     * @param jvmCpu JVM CPU 使用百分比
     * @param memory 宿主机内存使用百分比
     * @param jvmMemory JVM 内存使用百分比
     * @param disk 磁盘使用百分比
     * @param protocols 支持的协议列表，可为空列表
     * @param versions 导出的服务版本列表，可为空列表
     */
    public record Instance(String serviceName, String instanceId, String hostName, int port, long startupAt,
                           long sampledAt, long staleAt, InstanceStatus status, int weight, int connections,
                           double cpu, double jvmCpu, double memory, double jvmMemory, double disk,
                           List<String> protocols, List<String> versions) {
        /**
         * 封存协议和版本集合，避免心跳对象变化影响正在重试的快照。
         *
         * @param serviceName 已导出的服务名
         * @param instanceId 当前监听的实例身份
         * @param hostName 实例地址
         * @param port 实际监听的 RPC 端口
         * @param startupAt 启动时间，单位为纪元毫秒
         * @param sampledAt 采集时间，单位为纪元毫秒
         * @param staleAt 失联时间边界，单位为纪元毫秒
         * @param status 实例自身状态或治理禁用状态
         * @param weight 有效路由权重
         * @param connections 当前连接数
         * @param cpu 宿主机 CPU 使用百分比
         * @param jvmCpu JVM CPU 使用百分比
         * @param memory 宿主机内存使用百分比
         * @param jvmMemory JVM 内存使用百分比
         * @param disk 磁盘使用百分比
         * @param protocols 支持的协议集合，不可为空引用
         * @param versions 导出的服务版本集合，不可为空引用
         */
        public Instance {
            protocols = List.copyOf(protocols);
            versions = List.copyOf(versions);
        }
    }

    /**
     * 采集时该服务实例的状态。失联由查询端根据快照的时间边界判定。
     */
    public enum InstanceStatus {
        NORMAL, BUSY, DISABLED
    }
}
