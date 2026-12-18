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
package io.github.lbkones.config.api;

import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * 接收配置中心订阅的变更通知。回调由具体客户端调度，监听方自行保证并发更新的一致性。
 */
@FunctionalInterface
public interface ConfigChange {

    /**
     * 处理当前配置项的最新解析结果，不修改客户端传入的映射。
     *
     * @param key 配置来源标识，Nacos 使用 Data ID 和分组组合
     * @param properties 最新属性，键和值均可能为空
     */
    void change(String key, Map<@Nullable String, @Nullable Object> properties);

}
