/*
 * Licensed to Apache Software Foundation (ASF) under one or more contributor
 * license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright
 * ownership. Apache Software Foundation (ASF) licenses this file to you under
 * the Apache License, Version 2.0 (the "License"); you may
 * not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package io.github.lbkones.registry;

import io.github.lbkones.pure.text.SP;
import lombok.NonNull;

import java.io.Closeable;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 统一注册与发现契约。服务可按路径发布和订阅，业务节点可按命名空间心跳、按名称发现。
 * 同一客户端的两种操作共享连接和生命周期。调用方在使用前启动，按短于租期的间隔发送心跳并在退出时关闭。
 * 监听器由后端调度，具体实现决定临时记录清理和路径锁的支持范围。
 */
public interface Registry extends Closeable {

    /**
     * 等待首次连接时，连续两次探测之间最多休眠一百毫秒，剩余预算不足时按实际余量等待。
     * 此上限只用于同步等待，与启动后的后台订阅轮询周期无关。
     */
    long CONNECTION_PROBE_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    /**
     * 初始化后端连接及订阅任务。禁用自动建表时，内置 JDBC 实现跳过初始化。
     *
     * @throws IllegalStateException 当前实例已经关闭
     * @throws RegistryException 后端初始化失败
     */
    void start();

    /**
     * 注册或续租当前进程提供的节点，并整体替换其服务名和指标。
     * 不允许以心跳覆盖管理端单独维护的启停策略。
     *
     * @param node 节点快照，非空，节点编号在命名空间内唯一
     * @throws IllegalStateException 尚未启动或已经关闭
     */
    void heartbeat(RegistryNode node);

    /**
     * 按完整业务名称查找可接收新请求的节点。
     *
     * @param serviceName 非空服务名，区分大小写，例如任务处理器名
     * @return 租约有效且未被停用的节点只读列表，无匹配时返回空列表
     * @throws IllegalStateException 尚未启动或已经关闭
     */
    List<RegistryNode> discover(String serviceName);

    /**
     * 列出命名空间内全部在线节点，以便管理端查看负载和停用状态。
     *
     * @return 在线节点只读列表，包含已暂停接收新请求的节点
     * @throws IllegalStateException 尚未启动或已经关闭
     */
    List<RegistryNode> nodes();

    /**
     * 设置独立于心跳的节点级策略，不影响已发出的请求。
     *
     * @param nodeId 命名空间内的稳定节点编号，不能为空
     * @param enabled 为真时允许发现该节点，为假时暂停所有服务的分发
     * @throws IllegalStateException 尚未启动或已经关闭
     */
    void setEnabled(String nodeId, boolean enabled);

    /**
     * 检查当前后端是否可用。
     *
     * @return 后端当前可用时返回 true
     */
    boolean isConnected();

    /**
     * 等待后端连接可用。
     *
     * @param timeout 非空的最长等待时间，零值或负值表示不限时
     * @throws RegistryException 等待超时或被中断
     */
    void connectUntilTimeout(@NonNull Duration timeout) throws RegistryException;

    /**
     * 订阅路径变化。后端发现匹配的数据新增、更新或删除时通知监听器。
     *
     * @param path     要订阅的路径
     * @param listener 接收事件的监听器
     */
    void subscribe(String path, SubscribeListener listener);

    /**
     * 订阅路径快照。默认在每次增量通知后读取一次直接子节点，支持批量推送的后端可覆盖。
     *
     * @param path 需要观察的注册路径
     * @param listener 接收该路径完整快照的监听器
     */
    default void subscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        subscribe(path, event -> listener.accept(new RegistrySnapshot(entries(path), RegistrySnapshot.Source.INITIAL)));
    }

    /**
     * 检查该路径是否已有订阅。
     *
     * @param path 要订阅的路径
     * @return 已注册增量或快照订阅时返回 true
     */
    boolean isSubscribe(String path);

    /**
     * 移除该路径的订阅和相关监听器。
     *
     * @param path 要取消的注册路径，不影响其他路径
     */
    void unsubscribe(String path);

    /**
     * 移除指定监听器，具体后端可在没有监听者时回收订阅。
     *
     * @param path 已订阅的注册路径
     * @param listener 订阅时传入的增量监听器
     * @throws UnsupportedOperationException 后端未实现单独取消增量监听
     */
    default void unsubscribe(String path, SubscribeListener listener) {
        throw new UnsupportedOperationException("This registry does not support removing individual listeners");
    }

    /**
     * 移除指定快照监听器，在没有其他监听者时可释放订阅资源。
     *
     * @param path 已订阅的注册路径
     * @param listener 订阅时传入的快照监听器
     * @throws UnsupportedOperationException 后端未实现单独取消快照监听
     */
    default void unsubscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        throw new UnsupportedOperationException("This registry does not support removing snapshot listeners");
    }

    /**
     * 添加连接状态变化监听器。
     *
     * @param listener 用于处理后端连接和恢复事件的非空监听器
     */
    void addConnectionStateListener(ConnectionListener listener);

    /**
     * 按完整路径读取一条注册记录。
     *
     * @param key 要查询的节点完整路径
     * @return 已注册的值，查无记录时返回 null
     * @throws RegistryException 后端读取失败
     */
    String get(String key) throws RegistryException;

    /**
     * 写入路径和值，已有记录时更新。
     *
     * @param key                完整路径，不能为空
     * @param value              注册值，不能为空
     * @param deleteOnDisconnect 是否为临时注册。清理时机由后端决定，JDBC 在正常关闭时清理，Nacos 节点使用临时实例
     */
    void put(String key, String value, boolean deleteOnDisconnect);

    /**
     * 删除完整路径对应的记录。
     *
     * @param key 待删除记录的完整路径
     */
    void delete(String key);

    /**
     * 列出路径下的直接子节点名称，返回值不带父路径前缀。
     *
     * @param key 父节点路径
     * @return 直接子节点的名称集合，无子节点时为空集合
     */
    Collection<String> children(String key);

    /**
     * 读取路径下直接子节点的完整路径和值。后端可覆盖此方法以减少逐条查询。
     *
     * @param path 父节点路径，末尾的分隔符可省略
     * @return 以完整路径为键的注册值映射，忽略未找到值的节点
     * @throws RegistryException 后端读取子节点失败
     */
    default Map<String, String> entries(String path) {
        String prefix = path.endsWith(SP.SLASH) ? path : path + SP.SLASH;
        Map<String, String> values = new LinkedHashMap<>();
        for (String child : children(path)) {
            String key = prefix + child;
            String value = get(key);
            if (value != null) {
                values.put(key, value);
            }
        }
        return values;
    }

    /**
     * 检查完整路径对应的记录是否存在。
     *
     * @param key 要检查的完整路径
     * @return 存在时返回 true
     */
    boolean exists(String key);

    /**
     * 尝试获取路径锁，调用方获取成功后负责释放。
     *
     * @param key 锁对应的完整路径
     * @return 成功持有锁时返回 true，获取失败或后端不支持时返回 false
     */
    boolean acquireLock(String key);

    /**
     * 尝试在给定时间内获取路径锁。
     *
     * @param key 锁对应的完整路径
     * @param timeout 最长等待时间，单位和非正值的含义由具体后端约定
     * @return 成功持有锁时返回 true，获取失败或后端不支持时返回 false
     */
    boolean acquireLock(String key, long timeout);

    /**
     * 释放当前客户端持有的路径锁。
     *
     * @param key 获取锁时使用的完整路径
     * @return 释放成功时返回 true，释放失败或后端不支持时返回 false
     */
    boolean releaseLock(String key);

    /**
     * 幂等释放客户端、订阅和本会话登记的临时数据，保留其他客户端的节点及持久策略。
     *
     * @throws RegistryException 后端资源释放失败
     */
    @Override
    void close();
}
