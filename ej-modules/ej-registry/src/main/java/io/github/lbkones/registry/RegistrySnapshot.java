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
package io.github.lbkones.registry;

import java.util.Map;

/**
 * 一个订阅路径的完整状态及更新来源，用于整体替换发现缓存。
 * 构造时保留传入映射，发布方需保证回调期间数据稳定，订阅者应按只读使用。
 *
 * @param values 节点完整路径与注册值
 * @param source 触发本次快照的后端操作
 */
public record RegistrySnapshot(Map<String, String> values, Source source) {
    /**
     * 标明后端生成快照的方式，便于区分首次读取、持续订阅和断线恢复。
     */
    public enum Source {
        /**
         * 直接读取当前状态，也用于只支持增量通知的后端回查完整快照。
         */
        INITIAL,
        /**
         * 定时轮询发现状态变化。
         */
        POLL,
        /**
         * 后端主动推送变化。
         */
        PUSH,
        /**
         * 重连后重新核对远端状态。
         */
        RECONNECT
    }
}
