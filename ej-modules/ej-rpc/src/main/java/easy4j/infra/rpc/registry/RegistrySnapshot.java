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
package easy4j.infra.rpc.registry;

import java.util.Map;

/**
 * 一个订阅路径的完整状态及更新来源。
 *
 * @param values 节点完整路径与注册值
 * @param source 触发本次快照的后端操作
 */
public record RegistrySnapshot(Map<String, String> values, Source source) {
    /**
     * 来源用于发现日志和排查订阅恢复行为。
     */
    public enum Source {
        /**
         * 注册后的首次状态读取。
         */
        INITIAL,
        /**
         * JDBC 定时读取。
         */
        POLL,
        /**
         * Nacos 主动推送。
         */
        PUSH,
        /**
         * Nacos 重连后直接核对远端状态。
         */
        RECONNECT
    }
}
