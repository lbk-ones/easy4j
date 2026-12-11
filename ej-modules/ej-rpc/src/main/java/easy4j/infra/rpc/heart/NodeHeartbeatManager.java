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
package easy4j.infra.rpc.heart;

import easy4j.infra.rpc.domain.RpcCallMetadata;
import java.util.Set;
import java.util.function.Function;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.pure.net.NetUtil;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.enums.LbType;
import easy4j.infra.rpc.enums.ServerStatus;
import easy4j.infra.rpc.registry.jdbc.ServiceManagement;
import easy4j.infra.rpc.server.RpcServer;
import easy4j.infra.rpc.server.ServerPortChannelManager;
import easy4j.infra.rpc.utils.MetricsCollector;
import easy4j.infra.rpc.utils.SystemMetrics;
import lombok.extern.slf4j.Slf4j;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.Collections;
import java.util.List;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.utils.Host;
import easy4j.infra.rpc.domain.RpcRequest;

@Slf4j
public class NodeHeartbeatManager {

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
    protected double maxSystemCpuUsagePercentageThresholds = 90;
    protected double maxJvmCpuUsagePercentageThresholds = 90;
    protected double maxSystemMemoryUsagePercentageThresholds = 90;
    protected double maxDiskUsagePercentageThresholds = 90;

    public NodeHeartbeatManager() {
        this(null, null, IntegratedFactory.getConfig(), Collections.singletonList("easy4j"));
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
        ServiceManagement currentServiceManagement = ServiceManagement.getServiceManagement(
                serviceName, new Host(RpcRequest.CurrentIpHolder.CURRENT_IP, actualPort), rpcConfig);
        int weight = currentServiceManagement.get(ServiceManagement::getWeight, rpcConfig, e -> e.getServer().getWeight());
        weight = dynamicWeight(currentServiceManagement, systemMetrics, Math.max(weight, 1));
        boolean disabled = currentServiceManagement.get(ServiceManagement::getDisabled, (e) -> false);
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

    private int dynamicWeight(ServiceManagement config, SystemMetrics systemMetrics, int weight) {
        LbType lbType = config.get(e -> e.getLbType() == null ? null : LbType.of(e.getLbType()), rpcConfig, E4jRpcConfig::getLbType);
        if (lbType == LbType.PERFORMANCE_BASED) {
            int baseWeight = weight * 2;
            int dynamicWeight;
            if (systemMetrics.getSystemCpuUsagePercentage() > 90) {
                dynamicWeight = Math.max(1, baseWeight / 4);
            } else if (systemMetrics.getSystemCpuUsagePercentage() > 70) {
                dynamicWeight = baseWeight / 2; // 高负载，权重减半
            } else if (systemMetrics.getSystemCpuUsagePercentage() < 30) {
                dynamicWeight = baseWeight * 2; // 低负载，权重翻倍
            } else {
                dynamicWeight = baseWeight; // 正常负载，用基础权重
            }
            return dynamicWeight;
        }
        return weight;
    }


    public static int getProcessID() {
        RuntimeMXBean runtimeMXBean = ManagementFactory.getRuntimeMXBean();
        return Integer.parseInt(runtimeMXBean.getName().split("@")[0]);
    }

}
