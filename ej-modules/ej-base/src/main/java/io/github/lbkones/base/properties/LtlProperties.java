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
package io.github.lbkones.base.properties;

import lombok.Data;

import java.time.Duration;

/**
 * 本地消息表配置。应用启动时绑定并校验，运行中的投递器使用启动时的配置。
 */
@Data
public class LtlProperties {
    /**
     * 是否装配本地消息表模块。
     */
    private boolean enable;
    /**
     * 是否由当前实例后台投递消息。
     */
    private boolean dispatchEnabled = true;
    /**
     * 是否允许在启动时创建消息表并补齐投递索引。
     */
    private boolean initializeSchema = true;
    /**
     * 每轮扫描的候选消息数。
     */
    private int batchSize = 100;
    /**
     * 一轮执行结束到下轮开始的间隔。
     */
    private Duration pollInterval = Duration.ofSeconds(1);
    /**
     * 一次投递的独占租期，应长于处理器的最长执行时间。
     */
    private Duration leaseDuration = Duration.ofMinutes(2);
    /**
     * 首次失败后的退避间隔。
     */
    private Duration retryDelay = Duration.ofSeconds(2);
    /**
     * 指数退避的上限。
     */
    private Duration maxRetryDelay = Duration.ofMinutes(5);
    /**
     * 首次投递之外默认允许的重试次数。
     */
    private int maxRetries = 3;
}
