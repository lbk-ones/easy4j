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
package io.github.lbkones.rpc.server;

import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.config.E4jServerConfig;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.heart.NodeHeartbeatInfo;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.utils.Host;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class Node implements Cloneable {
    /**
     * 非轮询注册中心容忍的心跳周期数。
     */
    private static final int HEARTBEAT_PERIODS = 3;
    /**
     * JDBC 摘除期限另含一次扫表间隔，使用较短的心跳等待窗口。
     */
    private static final int JDBC_HEARTBEAT_PERIODS = 2;


    private Host host;
    private boolean enabled;
    // 当前最后一次心跳信息
    private NodeHeartbeatInfo nodeHeartbeatInfo;

    public Node(Host host, boolean enabled) {
        this.host = host;
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return isEnabled(IntegratedFactory.getConfig());
    }

    /**
     * 结合节点停用状态、最后一次心跳和当前发现配置判定能否接收调用。
     *
     * @param config 当前消费者用于服务发现的配置
     * @return 节点启用且心跳没有过期时为真
     */
    public boolean isEnabled(E4jRpcConfig config) {
        if (!enabled) {
            return false;
        }
        if (nodeHeartbeatInfo != null) {
            long registryJdbcCheckPeriod = 0;
            if (config.getRegisterType() == RegisterType.JDBC) {
                registryJdbcCheckPeriod = config.getRegistryJdbcCheckPeriod();
            }
            E4jServerConfig server = config.getServer();
            Long heartInfoReportFixRateMilli = server.getHeartInfoReportFixRateMilli();
            if (heartInfoReportFixRateMilli != null) {
                /*
                 * JDBC 路径将一次扫表间隔算入失效时间。显式指定的死亡期限优先于推算值。
                 */
                int periods = registryJdbcCheckPeriod == 0 ? HEARTBEAT_PERIODS : JDBC_HEARTBEAT_PERIODS;
                long expiryMillis = heartInfoReportFixRateMilli * periods + registryJdbcCheckPeriod;
                Long heartDeathFixRateMilli = server.getHeartDeathFixRateMilli();
                if (heartDeathFixRateMilli != null) {
                    expiryMillis = heartDeathFixRateMilli;
                }
                long reportTime = nodeHeartbeatInfo.getReportTime();
                if (reportTime > 0 && (reportTime + expiryMillis) < SystemClock.now()) {
                    return false;
                }
            }
            return !nodeHeartbeatInfo.isDisabled();
        }
        return enabled;
    }

    public boolean supports(String protocol) {
        if (nodeHeartbeatInfo == null || nodeHeartbeatInfo.getProtocols() == null
                || nodeHeartbeatInfo.getProtocols().isEmpty()) {
            return RpcProtocols.EASY4J.equals(protocol);
        }
        return nodeHeartbeatInfo.getProtocols().contains(protocol);
    }

    /**
     * 校验实例是否提供指定版本及本次调用所需的序列化器。
     */
    public boolean supportsCall(String protocol, String version, SerializableType serialization) {
        if (nodeHeartbeatInfo == null || nodeHeartbeatInfo.getVersions() == null) {
            return false;
        }
        if (!nodeHeartbeatInfo.getVersions().contains(version)) {
            return false;
        }
        if (serialization == null) {
            return true;
        }
        if (RpcProtocols.HTTP.equals(protocol)) {
            return serialization == SerializableType.JACKSON;
        }
        return nodeHeartbeatInfo.getSerializations() != null
                && nodeHeartbeatInfo.getSerializations().contains(serialization);
    }

    @Override
    public Node clone() {
        try {
            return (Node) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }
}
