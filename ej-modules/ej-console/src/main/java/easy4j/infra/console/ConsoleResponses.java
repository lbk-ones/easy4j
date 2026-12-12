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
package easy4j.infra.console;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 运维控制台公开的响应结构。仅包含页面读取所需字段，保留已有 JSON 字段命名。
 */
public final class ConsoleResponses {
    /**
     * 仅作为响应类型的命名空间使用。
     */
    private ConsoleResponses() {
    }

    /**
     * 供浏览器渲染控制台顶部和首页的文案，空字符串表示隐藏对应文字。
     *
     * @param brandName 顶部品牌名
     * @param brandSubtitle 顶部品牌右侧的副标题
     * @param homeEyebrow 首页主标题上方的小字
     * @param homeTitle 首页主标题
     * @param homeDescription 首页主标题下方的说明
     * @param footerText 首页卡片下方的页脚文字
     */
    public record Appearance(String brandName, String brandSubtitle, String homeEyebrow, String homeTitle,
                             String homeDescription, String footerText) {
    }

    /**
     * 模块查询的通用响应状态；查询失败时携带供页面展示的原因。
     */
    @Getter
    @AllArgsConstructor
    public abstract static class Status {
        private final boolean available;
        private final String message;
    }

    /**
     * 控制台模块的列表快照。查询失败时只输出状态及原因。
     *
     * @param <T> 列表项类型
     */
    @Getter
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class Snapshot<T> extends Status {
        private final String scope;
        private final List<T> records;
        private final Integer limit;
        private final Boolean hasMore;
        private final Integer runningCount;

        /**
         * 创建列表快照。用可空字段体现分页和运行任务数是否适用于本接口。
         *
         * @param available 查询是否成功
         * @param message 查询失败原因，成功时为空
         * @param scope 结果范围，失败时为空
         * @param records 列表记录，失败时为空
         * @param limit 分页大小，不分页时为空
         * @param hasMore 是否还有更多数据，不分页时为空
         * @param runningCount 正在执行的调度任务数，其他模块留空
         */
        public Snapshot(boolean available, String message, String scope, List<T> records, Integer limit,
                        Boolean hasMore, Integer runningCount) {
            super(available, message);
            this.scope = scope;
            this.records = records;
            this.limit = limit;
            this.hasMore = hasMore;
            this.runningCount = runningCount;
        }
    }

    /**
     * 数据库锁的到期状态和创建信息。
     */
    @Getter
    public static final class Lock extends Expiration {
        private final Date createDate;
        private final String remark;

        /**
         * 构造锁列表项，保留锁的可空创建时间和备注。
         *
         * @param key 数据库锁键
         * @param expireDate 到期时间，可为空
         * @param status 到期状态标签
         * @param remainingSeconds 剩余有效期，单位为秒，无到期时间时为空
         * @param createDate 创建时间，可为空
         * @param remark 锁备注，可为空
         */
        public Lock(String key, Date expireDate, String status, Long remainingSeconds, Date createDate, String remark) {
            super(key, expireDate, status, remainingSeconds);
            this.createDate = createDate;
            this.remark = remark;
        }
    }

    /**
     * Redis 连接状态及可选的运行指标。
     */
    @Getter
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class Redis extends Status {
        private final String scope;
        private final String reply;
        private final Long elapsedMillis;
        private final String observedAt;
        private final RedisMetrics metrics;
        private final Boolean metricsUnavailable;

        /**
         * 构造 Redis 状态响应。
         *
         * @param available 是否取得连接状态
         * @param message 查询失败原因，成功时为空
         * @param scope 查询范围
         * @param reply PING 的返回值，可为空
         * @param elapsedMillis 获取响应的耗时，单位为毫秒
         * @param observedAt 采样时间，使用 ISO 8601 格式
         * @param metrics Redis 运行指标，未提供时为空
         * @param metricsUnavailable 指标读取受限时为 true，其余情况为空
         */
        public Redis(boolean available, String message, String scope, String reply, Long elapsedMillis,
                     String observedAt, RedisMetrics metrics, Boolean metricsUnavailable) {
            super(available, message);
            this.scope = scope;
            this.reply = reply;
            this.elapsedMillis = elapsedMillis;
            this.observedAt = observedAt;
            this.metrics = metrics;
            this.metricsUnavailable = metricsUnavailable;
        }
    }

    /**
     * 指标页面的一页数据及首页摘要。摘要以指标键索引值，系统快照由可选指标模块提供。
     */
    @Getter
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class Metrics extends Status {
        private final String scope;
        private final Map<String, Double> summary;
        private final List<Meter> records;
        private final List<MeterGroup> groups;
        private final Integer totalGroups;
        private final Integer limit;
        private final Boolean hasMore;
        private final Integer page;
        private final Object systemMetrics;
        private final Boolean systemMetricsUnavailable;

        /**
         * 构造指标快照，系统快照读取失败时可以继续返回注册表数据。
         *
         * @param available 注册表数据是否可用
         * @param message 注册表查询失败原因，成功时为空
         * @param scope 指标范围
         * @param summary 指标键及全局累计值
         * @param records 当前页的指标
         * @param groups 当前页的指标分组
         * @param totalGroups 查询匹配的分组数
         * @param limit 每页最大分组数
         * @param hasMore 是否还有下一页
         * @param page 当前页码，从 1 开始
         * @param systemMetrics 可选指标模块返回的系统快照
         * @param systemMetricsUnavailable 系统快照失败时为 true，其余情况为空
         */
        public Metrics(boolean available, String message, String scope, Map<String, Double> summary, List<Meter> records,
                       List<MeterGroup> groups, Integer totalGroups, Integer limit, Boolean hasMore, Integer page,
                       Object systemMetrics, Boolean systemMetricsUnavailable) {
            super(available, message);
            this.scope = scope;
            this.summary = summary;
            this.records = records;
            this.groups = groups;
            this.totalGroups = totalGroups;
            this.limit = limit;
            this.hasMore = hasMore;
            this.page = page;
            this.systemMetrics = systemMetrics;
            this.systemMetricsUnavailable = systemMetricsUnavailable;
        }
    }

    /**
     * 当前应用的模块与工具入口。
     */
    @Getter
    @AllArgsConstructor
    public static final class Overview {
        private final String scope;
        private final List<Module> records;
        private final List<Tool> tools;
    }

    /**
     * 单个运维模块的安装状态及可选原因。
     */
    @Getter
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class Module {
        private final String id;
        private final String label;
        private final boolean installed;
        private final String reason;
    }

    /**
     * 已检测的工具入口及其可用状态。
     */
    @Getter
    @AllArgsConstructor
    public static final class Tool {
        private final String id;
        private final String label;
        private final String url;
        private final boolean available;
    }

    /**
     * 数据源名称与实现类型。
     */
    @Getter
    @AllArgsConstructor
    public static final class DataSourceItem {
        private final String name;
        private final String type;
    }

    /**
     * 幂等和锁的过期状态。剩余时间以秒计，缺少到期时间时省略。
     */
    @Getter
    @AllArgsConstructor
    public static class Expiration {
        private final String key;
        private final Date expireDate;
        private final String status;
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private final Long remainingSeconds;
    }

    /**
     * 调度任务及下次触发时间。
     */
    @Getter
    @AllArgsConstructor
    public static final class Job {
        private final String name;
        private final String group;
        private final String status;
        private final String cron;
        private final Date nextFireTime;
    }

    /**
     * JDBC 注册中心条目，包含键、类型和最后更新时间。
     */
    @Getter
    @AllArgsConstructor
    public static final class RegistryEntry {
        private final String key;
        private final String type;
        private final Date lastUpdate;
    }

    /**
     * 单个指标及可公开的标签和值。
     */
    @Getter
    @AllArgsConstructor
    public static final class Meter {
        private final String name;
        private final String type;
        private final String description;
        private final String unit;
        private final List<String> tags;
        private final List<Measurement> measurements;
    }

    /**
     * 单项指标测量。非有限值记为空。
     */
    @Getter
    @AllArgsConstructor
    public static final class Measurement {
        private final String statistic;
        private final Double value;
    }

    /**
     * 一组同名前缀的指标。
     */
    @Getter
    @AllArgsConstructor
    public static final class MeterGroup {
        private final String prefix;
        private final List<Meter> records;
    }

    /**
     * Redis INFO 中选出的可公开指标。未提供的字段省略。
     */
    @Getter
    @AllArgsConstructor
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class RedisMetrics {
        private final String usedMemory;
        private final String maxmemory;
        private final String connectedClients;
        private final String keyspaceHits;
        private final String keyspaceMisses;
        private final String evictedKeys;
    }

    /**
     * 权限模块的用户列表项。
     */
    @Getter
    @AllArgsConstructor
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static final class User {
        private final Long userId;
        private final String username;
        private final String usernameCn;
        private final String nickName;
        private final Boolean isEnabled;
        private final Integer isDeleted;
    }

    /**
     * 权限模块的会话列表项。
     */
    @Getter
    @AllArgsConstructor
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static final class Session {
        private final Long sessionId;
        private final String username;
        private final Long userId;
        private final String ip;
        private final Integer isInvalid;
        private final Date createTime;
        private final Date lastUpdateTime;
    }

    /**
     * Flyway 迁移版本、执行状态和耗时。
     */
    @Getter
    @AllArgsConstructor
    public static final class Migration {
        private final String version;
        private final String description;
        private final String type;
        private final String state;
        private final String script;
        private final Date installedOn;
        private final Number executionTime;
    }
}
