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

import io.github.lbkones.rpc.enums.LbType;
import io.github.lbkones.rpc.heart.NodeHeartbeatManager;
import io.github.lbkones.rpc.utils.Host;

import java.util.List;

/**
 * 服务节点信息操作
 * 1、根据服务名称获取所有节点IP信息同时缓存
 * 1、根据服务名称负载均衡获取一个节点信息
 * 1、注册节点信息
 * 1、节点心跳信息上报
 *
 * @author  bokun
 * @since 2.0.1
 */
public interface ServerNode {

    /**
     * 根据服务名称获取所有节点IP信息同时缓存
     * @param serverName 服务名称
     * @return 所有节点信息
     */
    List<Node> getNodesByServerName(String serverName);

    /**
     * 根据服务名称负载均衡获取一个节点信息
     * @param serverName 服务名称
     * @param lbType 负载均衡方式
     * @return 选中的节点
     */
    Node selectNodeByServerName(String serverName, LbType lbType);

    /**
     * 清除指定主机
     * @param host
     */
    void invalidHost(Host host);

    /**
     * 定时上报
     */
    void registry(NodeHeartbeatManager nodeHeartbeatManager,String serviceName);

    /**
     * 卸载注册信息
     */
    void unRegistry();


}
