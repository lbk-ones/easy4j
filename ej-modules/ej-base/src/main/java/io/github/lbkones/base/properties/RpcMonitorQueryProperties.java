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

import io.github.lbkones.pure.system.SysConstant;
import lombok.Getter;
import lombok.Setter;

import java.time.Duration;

/**
 * easy4j.rpc-monitor.query 下的 RPC 监控只读查询配置，由应用启动时绑定。
 * 查询端可独立部署，并使用指向指标写入库的专用查询连接。
 */
@Getter
@Setter
public final class RpcMonitorQueryProperties {
    /**
     * 是否启用监控查询接口，默认未设置。显式设为 true 或 false 时优先使用该值。
     * 缺省时，写入端的 storage.type 与 storage.url 均未设置才随采集总开关启用。
     */
    private Boolean enabled;

    /**
     * 查询实例快照和调用窗口时使用的环境标识，应与目标数据的写入环境一致。
     * 缺省时继承本应用的采集环境，采集端默认值为 default。值不能为空白，最多 64 个字符。
     */
    private String environment;

    /**
     * 目标数据的原始窗口长度，用于选择趋势查询粒度，并随实例查询结果返回。
     * 缺省时继承本应用的采集周期，采集端默认值为 15s。必须是能整除 60 秒的正整数秒。
     */
    private Duration interval;

    /**
     * 实例快照和原始调用窗口的查询范围上限，最短为 5 分钟。
     * 缺省时继承本应用的原始数据保留期限，采集端默认值为 7d。
     */
    private Duration retention;

    /**
     * 一分钟汇总窗口的查询范围上限，不得短于原始数据的查询范围。
     * 缺省时继承本应用的一分钟汇总保留期限，采集端默认值为 30d。
     */
    private Duration minuteRetention;

    /**
     * 五分钟汇总窗口的查询范围上限，不得短于一分钟汇总的查询范围。
     * 缺省时继承本应用的五分钟汇总保留期限，采集端默认值为 90d。
     */
    private Duration fiveMinuteRetention;

    /**
     * 查询端的后端类型和连接信息，默认使用 JDBC 类型，连接信息缺省。
     * 内置实现通过此连接读取指标，查询账号只需具备监控表的读取权限。
     */
    private Datasource datasource = new Datasource();

    /**
     * 在补齐默认值后校验环境标识、原始窗口长度和三级查询范围。
     *
     * @throws IllegalArgumentException 监控环境、原始窗口长度或查询范围无效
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
     * 读取查询开关。查询开关、写入存储类型和写入地址均未设置时，使用采集总开关。
     *
     * @param collection 本应用的采集配置，提供采集总开关和写入存储配置
     * @return 当前应用是否启用监控查询
     */
    public boolean isQueryEnabled(RpcCollectionProperties collection) {
        return enabled != null ? enabled : collection.isEnabled() && !collection.getStorage().isConfigured();
    }

    /**
     * 在创建查询实现前，从采集配置补齐缺省的环境、窗口长度和三级查询范围。
     *
     * @param collection 本应用的采集配置，提供查询环境、窗口长度和查询范围的默认值
     */
    public void applyDefaults(RpcCollectionProperties collection) {
        if (environment == null) environment = collection.getEnvironment();
        if (interval == null) interval = collection.getInterval();
        if (retention == null) retention = collection.getRetention();
        if (minuteRetention == null) minuteRetention = collection.getMinuteRetention();
        if (fiveMinuteRetention == null) fiveMinuteRetention = collection.getFiveMinuteRetention();
    }

    /**
     * easy4j.rpc-monitor.query.datasource 下的只读查询连接配置。
     * 内置查询实现可使用此配置连接监控库，或复用应用的数据源。
     */
    @Getter
    @Setter
    public static final class Datasource {
        /**
         * 查询后端类型，未设置时使用 jdbc。
         * 旧值 mysql、postgresql 和 h2 仍使用 JDBC 实现，实际方言由数据库连接决定。
         * 使用其他后端时，应用需要提供 RpcMonitorQuery Bean。
         */
        private String type;

        /**
         * 监控库的 JDBC URL，非空白地址须以 jdbc: 开头，可追加 @用户名:密码。
         * 地址为空白或缺省时，使用应用中可唯一选定的数据源。
         */
        private String url;

        /**
         * 与查询 JDBC URL 配套的用户名，通常使用只读账号，默认未设置。
         */
        private String username;

        /**
         * 与查询 JDBC URL 配套的密码，默认未设置。
         */
        private String password;

        /**
         * 读取查询数据源类型，省略时使用通用 JDBC。
         *
         * @return 保存的类型值，未设置时返回 {@code jdbc}
         */
        public String getType() {
            return type == null ? SysConstant.RPC_MONITOR_STORAGE_JDBC : type;
        }
    }
}
