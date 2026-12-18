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
 * 控制嵌入式 Redis 监控采样。保留周期内的数据存于当前应用进程。
 */
@Data
public class RedisMonitorProperties {
    /**
     * 未设置时沿用控制台开关。
     */
    private Boolean enabled;
    private Duration interval = Duration.ofSeconds(15);
    private Duration retention = Duration.ofHours(1);
}
