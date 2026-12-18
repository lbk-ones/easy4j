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
 * 描述注册客户端与后端之间的连接状态。不同实现按实际探测能力发送状态变化，
 * 订阅者不应假定每次断开之前都能收到暂停事件。
 */
public enum ConnectionState {
    /**
     * 初次连接已建立。
     */
    CONNECTED,

    /**
     * 曾经不可用的连接已恢复，可重新核对临时注册和本地缓存。
     */
    RECONNECTED,

    /**
     * 连接暂时不可用，后端仍在等待恢复。
     */
    SUSPENDED,

    /**
     * 本次探测确认连接不可用，或者注册客户端已经关闭。
     */
    DISCONNECTED
}
