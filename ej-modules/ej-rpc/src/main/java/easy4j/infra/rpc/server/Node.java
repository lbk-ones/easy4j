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
package easy4j.infra.rpc.server;

import easy4j.infra.rpc.enums.SerializableType;
import io.github.lbkones.pure.time.SystemClock;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.config.E4jServerConfig;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.heart.NodeHeartbeatInfo;
import easy4j.infra.rpc.protocol.RpcProtocols;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.utils.Host;
import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class Node implements Cloneable {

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
                if (registryJdbcCheckPeriod == 0) {
                    heartInfoReportFixRateMilli = heartInfoReportFixRateMilli * 3;
                } else {
                    // jdbc时间减少，因为还要加上数据库扫表的间隔
                    heartInfoReportFixRateMilli = heartInfoReportFixRateMilli * 2;
                }
                // 超过这个时间就算失效
                long l = heartInfoReportFixRateMilli + registryJdbcCheckPeriod;
                Long heartDeathFixRateMilli = server.getHeartDeathFixRateMilli();
                if (heartDeathFixRateMilli != null) {
                    l = heartDeathFixRateMilli;
                }
                long reportTime = nodeHeartbeatInfo.getReportTime();
                if (reportTime > 0 && (reportTime + l) < SystemClock.now()) {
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
