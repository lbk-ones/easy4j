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

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/**
 * RPC 监控查询的响应模型集合，供查询实现和控制台接口共享。
 */
public final class RpcMonitorResponses {
    /**
     * 仅作为响应类型的命名空间使用。
     */
    private RpcMonitorResponses() {
    }

    /**
     * 当前环境的实例快照及最近有流量的服务。查询不可用时只包含状态和提示。
     */
    @Getter
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class Instances {
        private final boolean available;
        private final String message;
        private final Long intervalMillis;
        private final Long observedAt;
        private final List<Instance> instances;
        private final List<String> services;
    }

    /**
     * 单个服务实例的页面快照。采样时间和启动时间均为纪元毫秒，资源用量为百分比。
     */
    @Getter
    @AllArgsConstructor
    public static final class Instance {
        private final String serviceName;
        private final String instanceId;
        private final String hostName;
        private final int rpcPort;
        private final long startupAt;
        private final long sampledAt;
        private final String nodeStatus;
        private final int nodeWeight;
        private final int connectionCount;
        private final double cpuPercent;
        private final double jvmCpuPercent;
        private final double memoryPercent;
        private final double jvmMemoryPercent;
        private final double diskPercent;
        private final String protocols;
        private final String serviceVersions;
    }

    /**
     * 指定口径和时间范围内的趋势。起止时间为纪元毫秒，步长单位为毫秒。
     * 查询不可用时只包含状态和提示。
     */
    @Getter
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class Trend {
        private final boolean available;
        private final String message;
        private final String kind;
        private final Long from;
        private final Long to;
        private final Long stepMillis;
        private final List<Point> points;
    }

    /**
     * 一个趋势窗口的实例去重数、事件计数和累计耗时。窗口起点为纪元毫秒，累计耗时为纳秒。
     */
    @Getter
    @AllArgsConstructor
    public static final class Point {
        private final long slotAt;
        private final int reportedInstances;
        private final long callCount;
        private final long okCount;
        private final long durationCount;
        private final long durationNanos;
        private final long timeoutCount;
        private final long notSentCount;
        private final long unknownCount;
        private final long noProviderCount;
        private final long rejectedCount;
        private final long decodeCount;
        private final long writeErrorCount;
    }
}
