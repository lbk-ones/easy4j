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
package easy4j.infra.base.properties;

import lombok.Getter;
import lombok.Setter;

import java.time.Duration;

/**
 * RPC 采集和持久化设置。相同环境的写入者使用相同的窗口和保留策略。
 * 数据源凭证只供写入端使用，查询端由监控模块独立配置。
 */
@Getter
@Setter
public class RpcCollectionProperties {
    private boolean enabled;
    private boolean collect = true;
    private boolean cleanup = true;
    private boolean initializeSchema = true;
    private String environment = "default";
    private String jdbcUrl;
    private String username;
    private String password;
    private Storage storage = new Storage();
    private Duration interval = Duration.ofSeconds(15);
    private Duration retention = Duration.ofDays(7);
    private Duration minuteRetention = Duration.ofDays(30);
    private Duration fiveMinuteRetention = Duration.ofDays(90);

    /**
     * 校验采集窗口和保留策略，使原始数据可精确合并到自然分钟。
     *
     * @throws IllegalArgumentException 环境标识或时间配置无效
     */
    public void validate() {
        long millis = interval.toMillis();
        if (environment == null || environment.isBlank() || environment.length() > 64
                || millis < 1000 || millis % 1000 != 0 || 60_000 % millis != 0
                || !interval.equals(Duration.ofMillis(millis))) {
            throw new IllegalArgumentException("RPC 监控环境名最多 64 字符，采集周期须为可整除 60 秒的正整数秒");
        }
        if (retention.compareTo(Duration.ofMinutes(5)) < 0 || minuteRetention.compareTo(retention) < 0
                || fiveMinuteRetention.compareTo(minuteRetention) < 0) {
            throw new IllegalArgumentException("RPC 原始数据至少保留 5 分钟，各级保留时间应逐级递增或相等");
        }
    }

    /**
     * 内置仓储的后端类型和连接信息。其他存储可通过注册 RpcMetricStore 使用独立配置。
     */
    @Getter
    @Setter
    public static class Storage {
        private String type;
        private String url;
        private String username;
        private String password;

        /**
         * 读取配置的存储类型，省略时使用关系库实现。
         *
         * @return 存储类型，缺省为 jdbc
         */
        public String getType() {
            return type == null ? "jdbc" : type;
        }

        /**
         * 判断是否配置了新的独立写入数据源。
         *
         * @return 显式指定了存储类型或地址时返回 true
         */
        public boolean isConfigured() {
            return type != null || url != null;
        }
    }
}
