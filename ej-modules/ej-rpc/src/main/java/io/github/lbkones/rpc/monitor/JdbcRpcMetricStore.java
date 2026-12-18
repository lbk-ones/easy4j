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
package io.github.lbkones.rpc.monitor;

import io.github.lbkones.base.properties.RpcCollectionProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.AccessConfig;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.IWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.rpc.monitor.RpcMetricBatch.Instance;
import io.github.lbkones.pure.math.NumberUtil;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * RPC 指标的内置关系库存储。实体定义表结构，由 ej-db-access 执行建表和映射读写。
 * 每次上报在一个独立事务内替换原始窗口、重算汇总并更新实例快照。
 */
public final class JdbcRpcMetricStore implements RpcMetricStore {
    /**
     * 单次批量写入或清理的事务超时上限，单位为秒。
     */
    private static final int TRANSACTION_TIMEOUT_SECONDS = 8;
    /**
     * 隔离不同采集环境的 ORM 属性名。
     */
    private static final String ENVIRONMENT = "environment";
    /**
     * 限定上报进程的 ORM 属性名。
     */
    private static final String REPORTER = "reporter";
    /**
     * 区分原始、分钟和五分钟窗口的 ORM 属性名。
     */
    private static final String TIER = "tier";
    /**
     * 窗口起点对应的 ORM 属性名。
     */
    private static final String START_AT = "startAt";
    /**
     * 定位服务实例时的服务名属性。
     */
    private static final String SERVICE_NAME = "serviceName";
    /**
     * 定位服务实例时的实例标识属性。
     */
    private static final String INSTANCE_ID = "instanceId";
    /**
     * 按保留期清理快照的采样时刻属性。
     */
    private static final String SAMPLED_AT = "sampledAt";

    private static final long MINUTE = 60_000;
    private static final long FIVE_MINUTES = 5 * MINUTE;
    private final DataSource source;
    private final RpcCollectionProperties properties;
    private final IDBAccess database;
    private final TransactionTemplate transaction;
    private volatile boolean schemaReady;

    /**
     * 使用程序化采集配置创建关系库存储。
     *
     * @param source 已选择的监控数据源
     * @param properties 程序化采集使用的设置
     */
    public JdbcRpcMetricStore(DataSource source, RpcMonitorProperties properties) {
        this(source, (RpcCollectionProperties) properties);
    }

    /**
     * 固定 ORM 的写入数据源，延迟到首次写入或清理时连接数据库。
     *
     * @param source 已选择的监控数据源
     * @param properties 保留策略和建表配置
     */
    public JdbcRpcMetricStore(DataSource source, RpcCollectionProperties properties) {
        this.source = source;
        this.properties = properties;
        /*
         * 在创建时固定策略，独立调用的首次写入和定时清理都不能在后台重新触发建表。
         */
        schemaReady = !properties.isInitializeSchema() || Easy4j.isDbAutoDdlDisabled(null);

        /*
         * Spring 将同一事务中的 ORM 调用绑定到同一连接，并把剩余的事务时间传给 JDBC 语句。
         */
        DataSource transactionalSource = new TransactionAwareDataSourceProxy(source);
        AccessConfig config = new AccessConfig() {
            /**
             * 始终返回监控写入端的数据源，避免主业务 ORM 的线程级设置覆盖监控配置。
             *
             * @return 绑定事务的监控数据源代理
             */
            @Override
            public DataSource getDataSource() {
                return transactionalSource;
            }
        };
        config.setInTransaction(true).setPrintSqlIs(false);
        database = OrmFactory.get(config, null, false);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setTimeout(TRANSACTION_TIMEOUT_SECONDS);
    }

    /**
     * 根据窗口和快照实体初始化监控表。已有表由 DynamicDDL 检查缺失列，保留现有数据。
     * Spring 启动或首次写入时可以调用。DDL 连接独立于数据写入事务，
     * 完成两个实体的初始化后才记录成功状态，失败后可再次调用。
     */
    synchronized void initializeSchema() {
        if (schemaReady) {
            return;
        }
        for (Class<?> entity : List.of(RpcMonitorWindowRow.class, RpcMonitorInstanceRow.class)) {
            try (DynamicDDL ddl = new DynamicDDL(source, null, entity)) {
                ddl.autoDDLByJavaClass(true);
            }
        }
        schemaReady = true;
    }

    /**
     * 替换当前上报者的原始窗口，并基于同一事务中的原始数据重建汇总。
     * 重放同一批次时覆盖窗口，即使某个原始窗口变为空，相关汇总也会重新计算。
     *
     * @param batch 完整的原始窗口和实例快照，包含当前环境及上报者身份
     * @throws SQLException 底层 JDBC 写入或建表失败
     * @throws NumberFormatException 实例快照中的资源使用率为 NaN 或无穷大
     */
    @Override
    public void write(RpcMetricBatch batch) throws SQLException {
        inTransaction(() -> {
            if (!batch.windows().isEmpty()) {
                String environment = batch.environment();
                String reporter = batch.reporter();
                database.delete(reportedWindows(environment, reporter, SysConstant.RPC_MONITOR_TIER_RAW)
                        .in(START_AT, batch.windows().keySet()), RpcMonitorWindowRow.class);
                List<RpcMonitorWindowRow> rows = new ArrayList<>();
                batch.windows().forEach((start, series) -> series.forEach((key, counters) ->
                        rows.add(RpcMonitorWindowRow.from(environment, reporter, start, key, counters))));
                database.batchSave(rows, RpcMonitorWindowRow.class);

                rollup(environment, reporter, SysConstant.RPC_MONITOR_TIER_MINUTE,
                        MINUTE, batch.windows().keySet());
                rollup(environment, reporter, SysConstant.RPC_MONITOR_TIER_FIVE_MINUTES,
                        FIVE_MINUTES, batch.windows().keySet());
            }
            writeInstances(batch.environment(), batch.snapshots());
        });
    }

    /**
     * 重建指定层级的受影响窗口。通过 ORM 按时间查询原始行，在应用内按实例和调用口径合并计数。
     *
     * @param environment 监控环境
     * @param reporter 采集进程标识
     * @param tier 目标层级，1 为分钟，2 为五分钟
     * @param width 汇总窗口宽度，单位为毫秒
     * @param rawStarts 本次批次覆盖的原始窗口起点，单位为纪元毫秒
     */
    private void rollup(String environment, String reporter, int tier, long width, Set<Long> rawStarts) {
        Set<Long> starts = rawStarts.stream().map(start -> RpcMetricBatch.align(start, width))
                .collect(Collectors.toSet());
        database.delete(reportedWindows(environment, reporter, tier).in(START_AT, starts), RpcMonitorWindowRow.class);

        List<RpcMonitorWindowRow> summaries = new ArrayList<>();
        for (long start : starts) {
            var raw = database.query(reportedWindows(environment, reporter, SysConstant.RPC_MONITOR_TIER_RAW)
                    .gte(START_AT, start).lt(START_AT, start + width), RpcMonitorWindowRow.class);
            Map<SeriesKey, RpcMonitorWindowRow> bySeries = new LinkedHashMap<>();
            for (RpcMonitorWindowRow row : raw) {
                var key = new SeriesKey(row.serviceName, row.instanceId, row.kind);
                RpcMonitorWindowRow summary = bySeries.get(key);
                if (summary == null) {
                    bySeries.put(key, row.rollup(tier, start));
                } else {
                    summary.add(row);
                }
            }
            summaries.addAll(bySeries.values());
        }
        database.batchSave(summaries, RpcMonitorWindowRow.class);
    }

    /**
     * 构造当前上报者的窗口查询条件，调用方补齐需要操作的时间范围。
     *
     * @param environment 监控环境
     * @param reporter 采集进程标识
     * @param tier 需要操作的窗口层级
     * @return 固定到环境、上报者和层级的 ORM 条件
     */
    private static IWhereBuild reportedWindows(String environment, String reporter, int tier) {
        return WhereBuild.get().eq(ENVIRONMENT, environment).eq(REPORTER, reporter).eq(TIER, tier);
    }

    /**
     * 使用环境、服务和实例复合键替换本轮快照。在写入边界按采样值的十进制表示转换资源使用率，
     * 并将协议和版本映射为表中的显示文本。
     *
     * @param environment 监控环境
     * @param snapshots 本轮得到的快照，为空时无需写入
     * @throws NumberFormatException 实例快照中的资源使用率为 NaN 或无穷大
     */
    private void writeInstances(String environment, Collection<Instance> snapshots) {
        if (snapshots.isEmpty()) {
            return;
        }
        List<RpcMonitorInstanceRow> rows = new ArrayList<>(snapshots.size());
        for (Instance node : snapshots) {
            database.delete(WhereBuild.get().eq(ENVIRONMENT, environment)
                    .eq(SERVICE_NAME, node.serviceName()).eq(INSTANCE_ID, node.instanceId()), RpcMonitorInstanceRow.class);

            RpcMonitorInstanceRow row = new RpcMonitorInstanceRow();
            row.environment = environment;
            row.serviceName = node.serviceName();
            row.instanceId = node.instanceId();
            row.hostName = node.hostName();
            row.rpcPort = node.port();
            row.startupAt = node.startupAt();
            row.sampledAt = node.sampledAt();
            row.staleAt = node.staleAt();
            row.nodeStatus = node.status().name();
            row.nodeWeight = node.weight();
            row.connectionCount = node.connections();
            row.cpuPercent = NumberUtil.toBigDecimal(node.cpu());
            row.jvmCpuPercent = NumberUtil.toBigDecimal(node.jvmCpu());
            row.memoryPercent = NumberUtil.toBigDecimal(node.memory());
            row.jvmMemoryPercent = NumberUtil.toBigDecimal(node.jvmMemory());
            row.diskPercent = NumberUtil.toBigDecimal(node.disk());
            row.protocols = join(node.protocols(), RpcMonitorInstanceRow.PROTOCOLS_LENGTH);
            row.serviceVersions = join(node.versions(), RpcMonitorInstanceRow.VERSIONS_LENGTH);
            rows.add(row);
        }
        database.batchSave(rows, RpcMonitorInstanceRow.class);
    }

    /**
     * 清除各层级到期的窗口和长时间未上报的实例快照。
     *
     * @param environment 要执行保留策略的监控环境
     * @param now 当前时间，单位为纪元毫秒
     * @throws SQLException 底层 JDBC 清理或建表失败
     */
    @Override
    public void cleanup(String environment, long now) throws SQLException {
        inTransaction(() -> {
            /*
             * 原始数据按五分钟窗口保留完整边界，以便迟到的写入可以重算整组汇总。
             */
            Map<Integer, Long> cutoffs = new LinkedHashMap<>();
            cutoffs.put(SysConstant.RPC_MONITOR_TIER_RAW,
                    RpcMetricBatch.align(now - properties.getRetention().toMillis(), FIVE_MINUTES));
            cutoffs.put(SysConstant.RPC_MONITOR_TIER_MINUTE,
                    RpcMetricBatch.align(now - properties.getMinuteRetention().toMillis(), MINUTE));
            cutoffs.put(SysConstant.RPC_MONITOR_TIER_FIVE_MINUTES,
                    RpcMetricBatch.align(now - properties.getFiveMinuteRetention().toMillis(), FIVE_MINUTES));
            for (var cutoff : cutoffs.entrySet()) {
                database.delete(WhereBuild.get().eq(ENVIRONMENT, environment)
                        .eq(TIER, cutoff.getKey()).lt(START_AT, cutoff.getValue()), RpcMonitorWindowRow.class);
            }
            database.delete(WhereBuild.get().eq(ENVIRONMENT, environment)
                    .lt(SAMPLED_AT, now - properties.getRetention().toMillis()), RpcMonitorInstanceRow.class);
        });
    }

    /**
     * 在自动建表就绪后启动独立事务，保留编程式 JDBC 存储的受检异常约定。
     *
     * @param operation 当前事务中的 ORM 操作
     * @throws SQLException ORM 访问引发的底层 JDBC 异常
     */
    private void inTransaction(Runnable operation) throws SQLException {
        try {
            if (!schemaReady) {
                initializeSchema();
            }
            transaction.executeWithoutResult(status -> operation.run());
        } catch (DataAccessException failure) {
            if (failure.getCause() instanceof SQLException sqlFailure) {
                throw sqlFailure;
            }
            throw failure;
        }
    }

    /**
     * 将协议或版本列表拼为显示文本，并按现有字段长度截断。
     * 空列表使用一个空格，兼容会将空字符串当作 NULL 的数据库。
     *
     * @param values 采样得到的协议或版本列表
     * @param max 目标字段的最大字符长度
     * @return 可写入现有非空字段的文本
     */
    private static String join(List<String> values, int max) {
        String text = String.join(", ", values);
        if (text.isEmpty()) {
            return " ";
        }
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, Character.isHighSurrogate(text.charAt(max - 1)) ? max - 1 : max);
    }

    /**
     * 一个汇总窗口内的分组维度。上报者、环境和窗口时间由外层查询限定。
     *
     * @param serviceName 调用目标服务名
     * @param instanceId 调用观测实例标识
     * @param kind 调用观测口径
     */
    private record SeriesKey(String serviceName, String instanceId, String kind) {}
}
