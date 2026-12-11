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
 * 监控界面的数据源、读取范围及窗口粒度配置。
 * 查询端可与 RPC 应用独立部署，时间窗口默认与内置采集器保持一致。
 */
@Getter
@Setter
public final class RpcMonitorQueryProperties {
    private Boolean enabled;
    private String environment;
    private Duration interval;
    private Duration retention;
    private Duration minuteRetention;
    private Duration fiveMinuteRetention;
    private Datasource datasource = new Datasource();

    /**
     * 校验影响查询分组和可读范围的配置。
     *
     * @throws IllegalArgumentException 监控环境或窗口设置无效
     */
    public void validate() {
        long millis = interval.toMillis();
        if (environment == null || environment.isBlank() || environment.length() > 64
                || millis < 1000 || millis % 1000 != 0 || 60_000 % millis != 0
                || !interval.equals(Duration.ofMillis(millis))) {
            throw new IllegalArgumentException("监控查询环境名最多 64 字符，查询粒度须为可整除 60 秒的正整数秒");
        }
        if (retention.compareTo(Duration.ofMinutes(5)) < 0 || minuteRetention.compareTo(retention) < 0
                || fiveMinuteRetention.compareTo(minuteRetention) < 0) {
            throw new IllegalArgumentException("查询的原始数据范围至少为 5 分钟，各级读取范围应逐级递增或相等");
        }
    }

    /**
     * 读取查询开关，并在旧版共用写入配置下兼容启用只读接口。
     *
     * @param collection 当前环境的采集配置
     * @return 当前应用是否应装配监控查询接口
     */
    public boolean isQueryEnabled(RpcCollectionProperties collection) {
        return enabled != null ? enabled : collection.isEnabled() && !collection.getStorage().isConfigured();
    }

    /**
     * 补齐查询环境和粒度，并在兼容旧版共用配置时补齐数据源。显式配置读写分离时凭证独立。
     *
     * @param collection 用于补齐查询范围和兼容旧版配置的采集配置
     */
    public void applyDefaults(RpcCollectionProperties collection) {
        if (environment == null) environment = collection.getEnvironment();
        if (interval == null) interval = collection.getInterval();
        if (retention == null) retention = collection.getRetention();
        if (minuteRetention == null) minuteRetention = collection.getMinuteRetention();
        if (fiveMinuteRetention == null) fiveMinuteRetention = collection.getFiveMinuteRetention();
        if (enabled == null && !datasource.isConfigured() && !collection.getStorage().isConfigured()) {
            datasource.setUrl(collection.getJdbcUrl());
            datasource.setUsername(collection.getUsername());
            datasource.setPassword(collection.getPassword());
        }
    }

    /**
     * 面向监控查询的连接配置。部署时可传入专用的只读账号。
     */
    @Getter
    @Setter
    public static final class Datasource {
        private String type;
        private String url;
        private String username;
        private String password;

        /**
         * 读取查询数据源类型，省略时使用通用 JDBC。
         *
         * @return 查询数据源类型
         */
        public String getType() {
            return type == null ? "jdbc" : type;
        }

        /**
         * 判断查询端是否有自己的数据源设置。
         *
         * @return 配置过任一连接属性时返回 true
         */
        boolean isConfigured() {
            return type != null || url != null || username != null || password != null;
        }
    }
}
