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
package io.github.lbkones.rpcmonitor.query;

import io.github.lbkones.base.properties.RpcMonitorQueryProperties;
import io.github.lbkones.dbaccess.orm.AccessConfig;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static io.github.lbkones.rpcmonitor.query.RpcMonitorResponses.*;
import static io.github.lbkones.pure.system.SysConstant.RPC_MONITOR_TIER_FIVE_MINUTES;
import static io.github.lbkones.pure.system.SysConstant.RPC_MONITOR_TIER_MINUTE;
import static io.github.lbkones.pure.system.SysConstant.RPC_MONITOR_TIER_RAW;

/**
 * 使用 ej-db-access ORM 读取 RPC 窗口和快照。
 * 数据源固定为监控后台配置，支持单独部署及只读凭证，按请求加载所需数据。
 */
final class JdbcRpcMonitorQuery implements RpcMonitorQuery {
    private static final long MINUTE = 60_000;
    private static final long FIVE_MINUTES = 5 * MINUTE;
    private static final int DEFAULT_RANGE_MINUTES = 60;
    private static final int MAX_RANGE_MINUTES = 129_600;
    private static final int MAX_POINTS = 1100;
    private final RpcMonitorQueryProperties properties;
    private final IDBAccess database;

    /**
     * 使用 ej-db-access 创建独立查询对象，构造阶段不连接数据库。
     *
     * @param source 已选择的查询数据源
     * @param properties 当前查询范围与时序粒度设置
     */
    JdbcRpcMonitorQuery(DataSource source, RpcMonitorQueryProperties properties) {
        this.properties = properties;
        AccessConfig config = new AccessConfig() {
            /**
             * 避免控制台请求线程的动态数据源切换影响监控查询。
             *
             * @return 监控查询专用数据源
             */
            @Override
            public DataSource getDataSource() {
                return source;
            }
        };
        config.setPrintSqlIs(false);
        database = OrmFactory.get(config, null, false);
    }

    /**
     * 查询各服务最近一次上报的实例信息。失联状态根据快照中的过期时间动态计算。
     *
     * @return 实例列表、最近有调用记录的服务名和当前采集周期
     */
    @Override
    public Instances instances() {
        long now = System.currentTimeMillis();
        String environment = properties.getEnvironment();
        var snapshots = database.query(WhereBuild.get().eq("environment", environment)
                        .gte("sampledAt", now - properties.getRetention().toMillis())
                        .asc("serviceName", "hostName", "rpcPort").desc("startupAt"), RpcMonitorInstanceView.class);
        var services = database.query(WhereBuild.get().eq("environment", environment).eq("tier", RPC_MONITOR_TIER_FIVE_MINUTES)
                        .gte("startAt", align(now - Duration.ofHours(24).toMillis(), FIVE_MINUTES))
                        .select("serviceName").groupBy("serviceName").asc("serviceName"), RpcMonitorWindowView.class);
        return new Instances(true, null, properties.getInterval().toMillis(), now,
                snapshots.stream().map(snapshot -> instanceResponse(snapshot, now)).toList(),
                services.stream().map(RpcMonitorWindowView::getServiceName).toList());
    }

    /**
     * 在响应组装时将十进制资源使用率转换为控制台实例接口使用的浮点值，
     * 并复原持久化时为空列表保留的占位空格。
     *
     * @param snapshot ORM 读取的实例快照，包含过期时间
     * @param now 当前时间，单位为纪元毫秒
     * @return 实例详情及根据当前时间计算的状态
     */
    private static Instance instanceResponse(RpcMonitorInstanceView snapshot, long now) {
        return new Instance(
                snapshot.serviceName, snapshot.instanceId, snapshot.hostName, snapshot.rpcPort,
                snapshot.startupAt, snapshot.sampledAt, snapshot.staleAt < now ? "STALE" : snapshot.nodeStatus,
                snapshot.nodeWeight, snapshot.connectionCount,
                snapshot.cpuPercent.doubleValue(), snapshot.jvmCpuPercent.doubleValue(),
                snapshot.memoryPercent.doubleValue(), snapshot.jvmMemoryPercent.doubleValue(),
                snapshot.diskPercent.doubleValue(),
                " ".equals(snapshot.protocols) ? "" : snapshot.protocols,
                " ".equals(snapshot.serviceVersions) ? "" : snapshot.serviceVersions
        );
    }

    /**
     * 查询已结束的趋势窗口。根据保留期和展示点数选择可用的最细分辨率。
     *
     * @param minutes 请求范围的分钟数，默认一小时，最多九十天
     * @param service 精确服务名，空值查询全部服务
     * @param instance 精确实例身份，空值跨实例汇总
     * @param kind 观测口径，空值取服务端网络调用
     * @return 已完成窗口的起止时间、步长和实际收到的统计点
     */
    @Override
    public Trend trend(Integer minutes, String service, String instance, String kind) {
        int requestedMinutes = minutes == null ? DEFAULT_RANGE_MINUTES : minutes;
        long range = Math.min(MAX_RANGE_MINUTES, Math.max(1, requestedMinutes)) * MINUTE;
        long raw = properties.getInterval().toMillis();
        /*
         * 选取同时满足保留期和采样点上限的最细粒度，一次确定层级、步长和保留期。
         */
        int tier;
        long storedStep;
        long retention;
        if (range <= properties.getRetention().toMillis() && range / raw <= MAX_POINTS) {
            tier = RPC_MONITOR_TIER_RAW;
            storedStep = raw;
            retention = properties.getRetention().toMillis();
        } else if (range <= properties.getMinuteRetention().toMillis() && range / MINUTE <= MAX_POINTS) {
            tier = RPC_MONITOR_TIER_MINUTE;
            storedStep = MINUTE;
            retention = properties.getMinuteRetention().toMillis();
        } else {
            tier = RPC_MONITOR_TIER_FIVE_MINUTES;
            storedStep = FIVE_MINUTES;
            retention = properties.getFiveMinuteRetention().toMillis();
        }
        long requestedRange = Math.min(range, retention);
        long step = storedStep * Math.max(1, (requestedRange + storedStep * MAX_POINTS - 1) / (storedStep * MAX_POINTS));
        long to = align(System.currentTimeMillis(), step);
        long from = align(to - requestedRange, step);
        String normalizedKind = kind == null || kind.isBlank() ? "SERVER" : kind;

        /*
         * 分段读取长时间范围，每段边界对齐到展示窗口。
         * 对同一展示点按实例去重并累加各上报者的计数，避免依赖数据库的时间运算和分组别名规则。
         */
        List<Point> points = new ArrayList<>();
        long segment = step * Math.max(1, storedStep * MAX_POINTS / step);
        for (long start = from; start < to; start += segment) {
            var rows = database.query(WhereBuild.get().eq("environment", properties.getEnvironment()).eq("tier", tier)
                    .gte("startAt", start).lt("startAt", Math.min(start + segment, to)).eq("kind", normalizedKind)
                    .eq(service != null && !service.isBlank(), "serviceName", service)
                    .eq(instance != null && !instance.isBlank(), "instanceId", instance)
                    .asc("startAt"), RpcMonitorWindowView.class);
            appendTrendPoints(rows, step, points);
        }
        return new Trend(true, null, normalizedKind, from, to, step, points);
    }

    /**
     * 将按时间排序且位于同一查询分段的记录合并到展示窗口。
     * 同一时刻只有一个待完成的点，实例去重集合在切换窗口时释放。
     *
     * @param rows ORM 查询到的调用窗口，按窗口起点升序排列
     * @param step 展示窗口宽度，单位为毫秒
     * @param points 接收合并后的趋势点，沿用时间升序
     */
    private static void appendTrendPoints(List<RpcMonitorWindowView> rows, long step, List<Point> points) {
        TrendPoint point = null;
        for (RpcMonitorWindowView row : rows) {
            long slot = align(row.startAt, step);
            if (point == null || slot != point.slot) {
                if (point != null) {
                    points.add(point.response());
                }
                point = new TrendPoint(slot);
            }
            point.add(row);
        }
        if (point != null) {
            points.add(point.response());
        }
    }

    /**
     * 将查询边界对齐到指定窗口。
     *
     * @param millis 纪元毫秒
     * @param width 窗口宽度，单位毫秒
     * @return 对齐后的窗口起点
     */
    private static long align(long millis, long width) {
        return Math.floorDiv(millis, width) * width;
    }

    /**
     * 汇总一个展示窗口的调用计数。实例集合只在组装当前趋势点时使用。
     */
    private static final class TrendPoint {
        private final long slot;
        private final Set<String> instances = new HashSet<>();
        private long callCount;
        private long okCount;
        private long durationCount;
        private long durationNanos;
        private long timeoutCount;
        private long notSentCount;
        private long unknownCount;
        private long noProviderCount;
        private long rejectedCount;
        private long decodeCount;
        private long writeErrorCount;

        /**
         * 创建一个空的展示点，调用方随后按 ORM 查询结果累加计数。
         *
         * @param slot 展示窗口起点，单位为纪元毫秒
         */
        private TrendPoint(long slot) {
            this.slot = slot;
        }

        /**
         * 将行内所有计数累加到当前点，重复上报者的相同实例只计为一个实例。
         *
         * @param row 与当前展示时间对齐的调用窗口行
         */
        private void add(RpcMonitorWindowView row) {
            instances.add(row.instanceId);
            callCount += row.callCount;
            okCount += row.okCount;
            durationCount += row.durationCount;
            durationNanos += row.durationNanos;
            timeoutCount += row.timeoutCount;
            notSentCount += row.notSentCount;
            unknownCount += row.unknownCount;
            noProviderCount += row.noProviderCount;
            rejectedCount += row.rejectedCount;
            decodeCount += row.decodeCount;
            writeErrorCount += row.writeErrorCount;
        }

        /**
         * 生成控制台使用的趋势点字段。
         *
         * @return 包含实例去重数、分项计数和累计耗时的响应数据
         */
        private Point response() {
            return new Point(slot, instances.size(), callCount, okCount, durationCount, durationNanos,
                    timeoutCount, notSentCount, unknownCount, noProviderCount, rejectedCount, decodeCount, writeErrorCount);
        }
    }
}
