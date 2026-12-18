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
 * 监听订阅路径下单条记录的新增、更新和删除。需要整体替换本地缓存时，
 * 可改用 {@link Registry#subscribeSnapshot} 注册快照回调。
 */
@FunctionalInterface
public interface SubscribeListener {

    /**
     * 在后端通知线程中处理变化，耗时业务应自行移交到业务线程。
     *
     * @param event 订阅路径、记录完整路径、变化类型和对应数据，回调中应按只读使用
     */
    void notify(Event event);
}
