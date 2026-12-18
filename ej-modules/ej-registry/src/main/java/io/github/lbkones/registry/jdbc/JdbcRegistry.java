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
package io.github.lbkones.registry.jdbc;

import io.github.lbkones.registry.PollingRegistry;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryException;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 将路径订阅和轮询协议接入共享 JDBC 注册存储。
 * 启动时初始化存储，登记监听器时才启用轮询，关闭时先停订阅再清理本实例的临时节点。
 * 兼容现有 RPC 路径、数据格式和注册表，节点心跳由业务方定期写入。
 */
public class JdbcRegistry extends PollingRegistry {

    /**
     * 节点心跳按会话隔离，停用策略按稳定节点编号保存，目录名必须兼容已有注册库。
     */
    private static final String LIVE_DIRECTORY = "/live";
    private static final String PAUSED_DIRECTORY = "/paused";

    private final JdbcRegistryStore store;
    private final String livePath;
    private final String pausedPath;
    private final String session = UUID.randomUUID().toString();

    /**
     * 使用统一默认轮询周期创建注册中心。
     *
     * @param jdbc 注册库连接管理器，非空
     */
    public JdbcRegistry(RegistryConnections jdbc) {
        this(jdbc, new RegistryConfig().getRegistryJdbcCheckPeriod());
    }

    /**
     * 为独立注册客户端设置轮询周期，延迟到首次连接时解析实际数据源。
     *
     * @param jdbc 注册库连接管理器，非空
     * @param periodMillis 快照轮询间隔，正整数毫秒
     * @throws IllegalArgumentException 轮询周期不是正数
     */
    public JdbcRegistry(RegistryConnections jdbc, long periodMillis) {
        this(jdbc, periodMillis, RegistryConfig.DEFAULT_NODE_NAMESPACE, RegistryConfig.DEFAULT_NODE_TTL_MILLIS);
    }

    /**
     * 路径订阅和节点心跳共用同一个存储会话。命名空间及节点编号取摘要，
     * 保持旧路径格式，并隔离 SQL 通配符和数据库排序规则。
     *
     * @param jdbc 注册库连接管理器，非空
     * @param periodMillis 快照轮询间隔，正整数毫秒
     * @param namespace 业务节点的非空命名空间
     * @param ttlMillis 节点租期，正整数毫秒
     * @throws IllegalArgumentException 命名空间为空或时间间隔非正数
     */
    public JdbcRegistry(RegistryConnections jdbc, long periodMillis, String namespace, long ttlMillis) {
        super(periodMillis, namespace, ttlMillis);
        store = new JdbcRegistryStore(jdbc);
        String prefix = SysConstant.REGISTRY_NODE_ROOT + DigestUtil.sha256Hex(namespace);
        livePath = prefix + LIVE_DIRECTORY;
        pausedPath = prefix + PAUSED_DIRECTORY;
    }

    /**
     * 全局禁用自动建表时跳过表探测和订阅轮询。
     *
     * @return 允许建表且注册表就绪时返回真
     * @throws RegistryException 注册表初始化失败
     */
    @Override
    protected boolean open() {
        try {
            return store.initialize() && super.open();
        } catch (IllegalStateException e) {
            throw new RegistryException("无法初始化 JDBC 注册表", e);
        }
    }

    /**
     * 供轮询任务判断注册库是否恢复。
     *
     * @return 注册表可以访问时返回真
     */
    @Override
    public boolean isConnected() {
        return store.isConnected();
    }

    /**
     * 按完整注册路径读取节点或策略。
     *
     * @param key 非空完整路径
     * @return 未找到时返回 null
     */
    @Override
    public String get(String key) {
        return store.get(key);
    }

    /**
     * 只检查完整路径自身。
     *
     * @param key 非空完整路径
     * @return 存在时返回真
     */
    @Override
    public boolean exists(String key) {
        return store.exists(key);
    }

    /**
     * 写入业务方已编码的节点或策略，保留原临时节点的关闭语义。
     *
     * @param key 非空完整路径
     * @param value 非空注册值
     * @param deleteOnDisconnect 为真时在客户端关闭时清理该路径
     * @throws IllegalStateException 注册客户端尚未启动或已经关闭
     */
    @Override
    public synchronized void put(String key, String value, boolean deleteOnDisconnect) {
        requireStarted();
        store.put(key, value, deleteOnDisconnect);
    }

    /**
     * 删除指定路径并撤销清理登记。
     *
     * @param key 非空完整路径
     */
    @Override
    public synchronized void delete(String key) {
        store.delete(key);
    }

    /**
     * 读取单个服务路径的当前快照。
     *
     * @param path 规范化的非空服务路径
     * @return 路径自身及全部后代的完整键值
     */
    @Override
    protected Map<String, String> snapshot(String path) {
        return snapshots(List.of(path)).get(path);
    }

    /**
     * 将本轮订阅交给共享存储批量查询。
     *
     * @param paths 规范化的订阅路径集合，允许为空集合
     * @return 按订阅路径分组的完整键值快照
     */
    @Override
    protected Map<String, Map<String, String>> snapshots(Collection<String> paths) {
        return store.snapshots(paths);
    }

    /**
     * 按实例和进程会话续租，保护滚动重启时的新实例。
     *
     * @param node 最新的节点快照
     * @param value 已序列化的心跳及服务列表
     */
    @Override
    protected void publishNode(RegistryNode node, String value) {
        String path = livePath + SP.SLASH + DigestUtil.sha256Hex(node.getNodeId()) + SP.SLASH + session;
        put(path, value, true);
    }

    /**
     * 一次查询同时读取心跳及停用列表，策略值沿用稳定节点编号。
     *
     * @return 当前命名空间的节点及策略
     */
    @Override
    protected Snapshot nodeSnapshot() {
        var records = snapshots(List.of(livePath, pausedPath));
        return new Snapshot(records.get(livePath), Set.copyOf(records.get(pausedPath).values()));
    }

    /**
     * 持久保存停用编号，恢复时只删除策略行。
     *
     * @param nodeId 非空的稳定节点编号
     * @param enabled 允许分发时为真
     */
    @Override
    protected void changeEnabled(String nodeId, boolean enabled) {
        String key = pausedPath + SP.SLASH + DigestUtil.sha256Hex(nodeId);
        if (enabled) {
            delete(key);
        } else {
            put(key, nodeId, false);
        }
    }

    /**
     * 删除长期失联的本命名空间节点。
     *
     * @param before 心跳时间上界，单位毫秒
     */
    @Override
    protected void reclaim(long before) {
        store.deleteExpired(livePath, before);
    }

    /**
     * 先停止轮询线程，确保清理期间不再发出订阅通知。
     */
    @Override
    protected void release() {
        try {
            super.release();
        } finally {
            store.close();
        }
    }
}
