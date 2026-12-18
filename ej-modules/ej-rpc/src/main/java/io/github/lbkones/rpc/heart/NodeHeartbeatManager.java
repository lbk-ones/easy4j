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

import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.pure.text.SP;
import java.util.Set;
import java.util.function.Function;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.enums.LbType;
import io.github.lbkones.rpc.enums.ServerStatus;
import io.github.lbkones.registry.ServiceManagement;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.server.ServerPortChannelManager;
import io.github.lbkones.rpc.utils.MetricsCollector;
import io.github.lbkones.rpc.utils.SystemMetrics;
import lombok.extern.slf4j.Slf4j;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.Collections;
import java.util.List;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.rpc.domain.RpcRequest;

@Slf4j
public class NodeHeartbeatManager {
    /**
     * CPU、内存和磁盘繁忙判定的初始百分比阈值。
     */
    private static final int DEFAULT_OVERLOAD_PERCENT = 90;
    /**
     * 性能路由将超过该百分比的 CPU 负载判定为高负载。
     */
    private static final int HIGH_CPU_PERCENT = 70;
    /**
     * CPU 低于该百分比时允许增加权重。
     */
    private static final int LOW_CPU_PERCENT = 30;
    /**
     * 基础权重按两倍扩大，便于高负载时对整数权重减半。
     */
    private static final int WEIGHT_FACTOR = 2;
    /**
     * 严重过载时基础权重降至四分之一。
     */
    private static final int OVERLOAD_DIVISOR = 4;
    /**
     * 可参与调度的最小权重。
     */
    private static final int MIN_WEIGHT = 1;


    public static int port;
    private final Integer boundPort;
    private final Long startupTime;
    private final E4jRpcConfig rpcConfig;
    private final List<String> protocols;

    /**
     * 当前 RPC 服务端提供各服务的导出版本。
     */
    private Function<String, Set<String>> versions =
            ignored -> Set.of(RpcCallMetadata.DEFAULT_VERSION);

    /**
     * 绑定版本目录，供后续构造服务级心跳。
     */
    public void setVersions(Function<String, Set<String>> versions) {
        this.versions = versions;
    }
    private SystemMetrics lastMetrics;
    private long lastRefresh;
    private static final long METRICS_REFRESH_MILLIS = 2_000L;
    protected double maxSystemCpuUsagePercentageThresholds = DEFAULT_OVERLOAD_PERCENT;
    protected double maxJvmCpuUsagePercentageThresholds = DEFAULT_OVERLOAD_PERCENT;
    protected double maxSystemMemoryUsagePercentageThresholds = DEFAULT_OVERLOAD_PERCENT;
    protected double maxDiskUsagePercentageThresholds = DEFAULT_OVERLOAD_PERCENT;

    public NodeHeartbeatManager() {
        this(null, null, IntegratedFactory.getConfig(), Collections.singletonList(RpcProtocols.EASY4J));
    }

    public NodeHeartbeatManager(Integer boundPort, Long startupTime, E4jRpcConfig config, List<String> protocols) {
        this.boundPort = boundPort;
        this.startupTime = startupTime;
        this.rpcConfig = config;
        this.protocols = protocols;
    }

    public static void initPort(int port_) {
        port = port_;
    }

    public boolean isOverload(SystemMetrics systemMetrics) {
        if (systemMetrics.getSystemCpuUsagePercentage() > maxSystemCpuUsagePercentageThresholds) {
            log.debug(
                    "OverLoad: the system cpu usage: {} is over then the maxSystemCpuUsagePercentageThresholds {}",
                    systemMetrics.getSystemCpuUsagePercentage(), maxSystemCpuUsagePercentageThresholds);
            return true;
        }
        if (systemMetrics.getJvmCpuUsagePercentage() > maxJvmCpuUsagePercentageThresholds) {
            log.debug(
                    "OverLoad: the jvm cpu usage: {} is over then the maxJvmCpuUsagePercentageThresholds {}",
                    systemMetrics.getJvmCpuUsagePercentage(), maxJvmCpuUsagePercentageThresholds);
            return true;
        }
        if (systemMetrics.getDiskUsedPercentage() > maxDiskUsagePercentageThresholds) {
            log.debug("OverLoad: the DiskUsedPercentage: {} is over then the maxDiskUsagePercentageThresholds {}",
                    systemMetrics.getDiskUsedPercentage(), maxDiskUsagePercentageThresholds);
            return true;
        }
        if (systemMetrics.getSystemMemoryUsedPercentage() > maxSystemMemoryUsagePercentageThresholds) {
            log.debug(
                    "OverLoad: the SystemMemoryUsedPercentage: {} is over then the maxSystemMemoryUsagePercentageThresholds {}",
                    systemMetrics.getSystemMemoryUsedPercentage(), maxSystemMemoryUsagePercentageThresholds);
            return true;
        }
        return false;
    }

    public NodeHeartbeatInfo buildHeart() {
        return buildHeart(rpcConfig.getServer().getServerName());
    }

    /**
     * 系统指标按固定间隔复用。每次上报仍重新读取当前服务的治理设置，并更新心跳时间和连接数。
     */
    public synchronized NodeHeartbeatInfo buildHeart(String serviceName) {
        long now = SystemClock.now();
        if (lastMetrics == null || now - lastRefresh >= METRICS_REFRESH_MILLIS) {
            lastMetrics = new MetricsCollector().collectAllMetrics();
            lastRefresh = SystemClock.now();
        }
        SystemMetrics systemMetrics = lastMetrics;

        int actualPort = boundPort == null ? port : boundPort;
        ServiceManagement currentServiceManagement = IntegratedFactory.getServiceManagement(
                serviceName, new Host(RpcRequest.CurrentIpHolder.CURRENT_IP, actualPort), rpcConfig);
        int weight = currentServiceManagement.get(ServiceManagement::getWeight, rpcConfig, e -> e.getServer().getWeight());
        weight = dynamicWeight(currentServiceManagement, systemMetrics, Math.max(weight, MIN_WEIGHT));
        boolean disabled = Boolean.TRUE.equals(currentServiceManagement.getDisabled());
        int processID = getProcessID();
        return new NodeHeartbeatInfo()
                .setProcessId(processID)
                .setStartupTime(startupTime == null ? RpcServer.getStartTime() : startupTime)
                .setReportTime(SystemClock.now())
                .setJvmCpuUsage(systemMetrics.getJvmCpuUsagePercentage())
                .setCpuUsage(systemMetrics.getSystemCpuUsagePercentage())
                .setJvmMemoryUsage(systemMetrics.getJvmMemoryUsedPercentage())
                .setMemoryUsage(systemMetrics.getSystemMemoryUsedPercentage())
                .setDiskUsage(systemMetrics.getDiskUsedPercentage())
                .setServerStatus(isOverload(systemMetrics) ? ServerStatus.BUSY : ServerStatus.NORMAL)
                .setHost(NetUtil.getLocalhost().getHostAddress())
                .setWeight(weight)
                .setDisabled(disabled)
                .setConn(ServerPortChannelManager.countChannelByPort(actualPort))
                .setPort(actualPort)
                .setProtocols(protocols)
                .setVersions(versions.apply(serviceName))
                .setSerializations(rpcConfig.getServer().getSerializations());
    }

    /**
     * 按系统 CPU 百分比推算下一轮上报权重，其他负载均衡策略保留配置值。
     *
     * @param config 服务维度的路由策略
     * @param systemMetrics 最近采集的节点资源数据
     * @param weight 已经校验为正数的节点权重
     * @return 本次心跳携带的动态权重
     */
    private int dynamicWeight(ServiceManagement config, SystemMetrics systemMetrics, int weight) {
        LbType lbType = config.get(e -> e.getLbType() == null ? null : LbType.of(e.getLbType()), rpcConfig, E4jRpcConfig::getLbType);
        if (lbType == LbType.PERFORMANCE_BASED) {
            int baseWeight = weight * WEIGHT_FACTOR;
            int dynamicWeight;
            if (systemMetrics.getSystemCpuUsagePercentage() > DEFAULT_OVERLOAD_PERCENT) {
                dynamicWeight = Math.max(MIN_WEIGHT, baseWeight / OVERLOAD_DIVISOR);
            } else if (systemMetrics.getSystemCpuUsagePercentage() > HIGH_CPU_PERCENT) {
                dynamicWeight = baseWeight / WEIGHT_FACTOR;
            } else if (systemMetrics.getSystemCpuUsagePercentage() < LOW_CPU_PERCENT) {
                dynamicWeight = baseWeight * WEIGHT_FACTOR;
            } else {
                dynamicWeight = baseWeight;
            }
            return dynamicWeight;
        }
        return weight;
    }


    public static int getProcessID() {
        RuntimeMXBean runtimeMXBean = ManagementFactory.getRuntimeMXBean();
        return Integer.parseInt(runtimeMXBean.getName().split(SP.AT)[0]);
    }

}
