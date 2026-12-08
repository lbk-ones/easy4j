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

package easy4j.infra.rpc.registry;

import easy4j.infra.rpc.exception.RegistryException;
import lombok.NonNull;

import java.io.Closeable;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * RPC 注册中心统一接口。键采用路径形式，实例节点与服务治理策略使用不同的路径前缀。
 */
public interface Registry extends Closeable {

    /**
     * 初始化后端连接及订阅任务。服务注册和发现前应先启动。
     */
    void start();

    /**
     * 检查当前后端是否可用。
     *
     * @return 后端当前可用时返回 true
     */
    boolean isConnected();

    /**
     * 等待后端连接可用。
     *
     * @param timeout 最长等待时间，零值或负值表示不限时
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
     * 订阅一整个实例快照，用于后台直接更新发现缓存。
     */
    default void subscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        subscribe(path, event -> listener.accept(new RegistrySnapshot(entries(path), RegistrySnapshot.Source.INITIAL)));
    }

    /**
     * 检查该路径是否已有订阅。
     *
     * @param path 要订阅的路径
     */
    boolean isSubscribe(String path);

    /**
     * 移除该路径的订阅和相关监听器。
     */
    void unsubscribe(String path);

    /**
     * 移除指定监听器，具体后端可在没有监听者时回收订阅。
     */
    default void unsubscribe(String path, SubscribeListener listener) {
        throw new UnsupportedOperationException("This registry does not support removing individual listeners");
    }

    /**
     * 移除整表快照监听器，服务不再被引用时可释放底层资源。
     */
    default void unsubscribeSnapshot(String path, Consumer<RegistrySnapshot> listener) {
        throw new UnsupportedOperationException("This registry does not support removing snapshot listeners");
    }

    /**
     * 添加连接状态变化监听器。
     */
    void addConnectionStateListener(ConnectionListener listener);

    /**
     * 按完整路径读取值。查无记录时返回 null，后端操作失败时可能抛出 {@link RegistryException}。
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
     */
    void delete(String key);

    /**
     * 列出路径下的直接子节点名称，返回值不带父路径前缀。
     */
    Collection<String> children(String key);

    /**
     * 读取路径下直接子节点的完整路径和值。后端可覆盖此方法以减少逐条查询。
     */
    default Map<String, String> entries(String path) {
        String prefix = path.endsWith("/") ? path : path + "/";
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
     * 尝试获取路径锁。当前 JDBC 和 Nacos 实现返回 false。
     */
    boolean acquireLock(String key);

    /**
     * 尝试在给定时间内获取路径锁，具体超时单位由实现约定。当前 JDBC 和 Nacos 实现返回 false。
     */
    boolean acquireLock(String key, long timeout);

    /**
     * 释放路径锁。当前 JDBC 和 Nacos 实现返回 false。
     */
    boolean releaseLock(String key);
}
