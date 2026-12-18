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
 * easy4j.rpc.monitor 下的 RPC 指标采集和写入配置，由应用启动时绑定。
 * 写入同一监控库和环境的采集实例应使用相同的采集窗口和保留策略，保证汇总和清理口径一致。
 */
@Getter
@Setter
public class RpcCollectionProperties {
    /**
     * RPC 监控采集自动配置的总开关，默认 false。
     * 当 storage.type、storage.url 和查询开关均未设置时，查询随此开关启用。
     */
    private boolean enabled;

    /**
     * 是否自动注册内置采集器，默认 true。
     * 仅在总开关开启且应用尚未提供 RpcObserver 时生效。
     */
    private boolean collect = true;

    /**
     * 是否由采集器定期清理当前环境的过期数据，默认 true。
     * 内置 JDBC 存储按各级保留期限清理调用窗口，并按原始数据保留期限清理实例快照。
     */
    private boolean cleanup = true;

    /**
     * 是否由内置 JDBC 存储自动创建监控表和补齐缺失列，默认 true。
     * 启动时初始化失败会在后续采集时重试。设为 false 时，由部署方提前准备表结构。
     */
    private boolean initializeSchema = true;

    /**
     * 写入指标和清理过期数据时使用的监控环境标识，默认 default。
     * 值不能为空白，最多 64 个字符。查询端使用相同环境标识读取对应数据。
     */
    private String environment = "default";

    /**
     * 写入端的存储类型和连接信息，默认使用 JDBC 类型，连接信息缺省。
     * 容器提供 RpcMetricStore 时，采集器优先使用该存储。
     */
    private Storage storage = new Storage();

    /**
     * 原始指标窗口的长度和采集任务周期，默认 15s。
     * 必须是能整除 60 秒的正整数秒，使原始窗口可完整汇总到自然分钟。
     */
    private Duration interval = Duration.ofSeconds(15);

    /**
     * 原始调用窗口和实例快照的保留期限，默认 7d，最短为 5 分钟。
     */
    private Duration retention = Duration.ofDays(7);

    /**
     * 一分钟汇总窗口的保留期限，默认 30d，不得短于原始数据的保留期限。
     */
    private Duration minuteRetention = Duration.ofDays(30);

    /**
     * 五分钟汇总窗口的保留期限，默认 90d，不得短于一分钟汇总的保留期限。
     */
    private Duration fiveMinuteRetention = Duration.ofDays(90);

    /**
     * 在创建采集器前校验环境标识、采集窗口和三级保留期限，使原始数据可精确合并到自然分钟。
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
     * easy4j.rpc.monitor.storage 下的后端类型和连接信息。
     * 内置 JDBC 存储按此配置选择写入数据源，应用提供的存储可管理自己的连接配置。
     */
    @Getter
    @Setter
    public static class Storage {
        /**
         * 存储后端类型，未设置时使用 jdbc，匹配时忽略大小写。
         * 使用其他类型时，应用需要提供 RpcMetricStore Bean。
         */
        private String type;

        /**
         * 写入监控库的 JDBC URL，允许追加 @用户名:密码，缺省凭据使用同组分项。
         * 地址为空白或缺省时，使用应用中可唯一选定的数据源。
         */
        private String url;

        /**
         * 与本组 JDBC URL 配套的写入用户名，默认未设置。
         */
        private String username;

        /**
         * 与本组 JDBC URL 配套的写入密码，默认未设置。
         */
        private String password;

        /**
         * 读取配置的存储类型，省略时使用关系库实现。
         *
         * @return 保存的类型值，未设置时返回 {@code jdbc}
         */
        public String getType() {
            return type == null ? SysConstant.RPC_MONITOR_STORAGE_JDBC : type;
        }

        /**
         * 判断是否显式设置了写入类型或地址，供查询端决定是否需要单独开启查询。
         *
         * @return 存储类型或地址有任一项非 {@code null} 时返回 {@code true}
         */
        public boolean isConfigured() {
            return type != null || url != null;
        }
    }
}
