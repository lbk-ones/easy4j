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

/**
 * 接收注册后端连接变化，供调用方在重新连接后恢复注册或核对缓存。
 * 通知由后端线程或关闭注册中心的线程触发，监听器应尽快返回。
 */
@FunctionalInterface
public interface ConnectionListener {

    /**
     * 处理本次探测到的连接状态，具体后端可能只支持部分状态。
     *
     * @param newState 连接当前所处状态，不为空
     */
    void onUpdate(ConnectionState newState);
}
