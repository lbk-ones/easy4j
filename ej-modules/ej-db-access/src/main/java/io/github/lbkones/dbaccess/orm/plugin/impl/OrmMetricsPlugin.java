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
package io.github.lbkones.dbaccess.orm.plugin.impl;

import io.github.lbkones.dbaccess.orm.OperateType;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.plugin.IPlugin;
import io.github.lbkones.pure.core.Assert;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;

/**
 * 按最终操作类型累计 ORM 语句指标，供应用监控端点或指标采集器读取。
 * 作为 Spring Bean 注册并在插件列表中启用 ormMetricsPlugin，或将实例传给 AccessConfig.addPlugin。
 * 计数器随插件实例创建，可供多线程共享。不同数据源需要隔离统计时分别创建插件。
 * 仅保留固定数量的数值，不缓存 SQL、参数、表名、异常或连接，不启动后台线程。
 */
public final class OrmMetricsPlugin implements IPlugin {

    private final Map<OperateType, Counters> counters = new EnumMap<>(OperateType.class);

    /**
     * 一次性分配所有操作的计数器，发布后只更新各自的并发计数值。
     */
    public OrmMetricsPlugin() {
        for (var type : OperateType.values()) {
            counters.put(type, new Counters());
        }
    }

    /**
     * 提供插件配置与去重使用的名称。
     *
     * @return 固定的插件名
     */
    @Override
    public String getName() {
        return "ormMetricsPlugin";
    }

    /**
     * 记录一次 ORM 语句处理。分页的统计与取数分别记录，一次 JDBC 批处理按一条 ORM 语句记录。
     * 耗时包括 SQL 构建、执行、结果转换和对应插件回调，不包含借还连接和后续事务提交。
     *
     * @param context 已处理的语句上下文，尚未确定操作类型时跳过统计
     * @param elapsedNanos 本次耗时，单位纳秒
     * @param failure 失败时的原始异常，成功时为空
     */
    @Override
    public void afterStatement(RuntimeContext<?> context, long elapsedNanos, Throwable failure) {
        var operation = counters.get(context.getOperateType());
        if (operation == null) return;
        if (failure == null) {
            /*
             * 分页统计只返回一行标量，不能把总记录数重复算进取数行数。
             * 写入未取得精确行数时沿用执行器的估算，负值不应导致累计值下降。
             */
            int rows = switch (context.getOperateType().getRunnerType()) {
                case count -> 1;
                default -> Math.max(0, context.getEffectRows());
            };
            operation.rows.add(rows);
            operation.successes.increment();
        } else {
            /*
             * 同一上下文可能刚成功执行上一条语句。失败时不读取可能已过期的行数。
             */
            operation.failures.increment();
        }
        operation.totalNanos.add(elapsedNanos);
        operation.maxNanos.accumulate(elapsedNanos);
        if (elapsedNanos >= TimeUnit.MILLISECONDS.toNanos(context.getConfig().getSlowSqlTime())) {
            operation.slowStatements.increment();
        }
    }

    /**
     * 读取指定操作的累计值。各项独立并发采样，持续写入期间不保证同一时刻的一致性。
     *
     * @param type 操作类型，不能为空
     * @return 读取后不再变化的快照，未执行的操作各项为零
     * @throws IllegalArgumentException 类型为空
     */
    public Snapshot snapshot(OperateType type) {
        var operation = counters.get(Assert.notNull(type, "type"));
        return new Snapshot(operation.successes.sum(), operation.failures.sum(),
                operation.rows.sum(), operation.slowStatements.sum(),
                operation.totalNanos.sum(), operation.maxNanos.get());
    }

    /**
     * 按操作枚举的声明顺序采样，供监控端一次读取全部操作。
     *
     * @return 包括未执行操作的只读映射，读取不会清零计数器
     */
    public Map<OperateType, Snapshot> snapshot() {
        var result = new EnumMap<OperateType, Snapshot>(OperateType.class);
        for (var type : counters.keySet()) {
            result.put(type, snapshot(type));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * 每种操作独立的累加器，避免多个调用线程为一次语句统计争用同一把锁。
     */
    private static final class Counters {
        private final LongAdder successes = new LongAdder();
        private final LongAdder failures = new LongAdder();
        private final LongAdder rows = new LongAdder();
        private final LongAdder slowStatements = new LongAdder();
        private final LongAdder totalNanos = new LongAdder();
        private final LongAccumulator maxNanos = new LongAccumulator(Long::max, 0L);
    }

    /**
     * 单个操作类型自插件创建以来的累计指标。成功只表示语句处理完成，事务回滚不撤销统计。
     *
     * @param successes 成功次数
     * @param failures 失败次数，包括 SQL 构建、校验或结果处理失败
     * @param rows 成功返回或写入的行数，计数按一行统计，存在性查询只在命中时计一行
     * @param slowStatements 处理耗时达到当前 ORM 慢查询毫秒阈值的次数，包括失败语句
     * @param totalNanos 全部语句的累计处理耗时，单位纳秒
     * @param maxNanos 单次最长处理耗时，单位纳秒
     */
    public record Snapshot(long successes, long failures, long rows, long slowStatements,
                           long totalNanos, long maxNanos) {
        /**
         * 汇总成功和失败次数，计算平均耗时时应先判断总次数是否为零。
         *
         * @return 该类型已完成的语句处理总次数
         */
        public long executions() {
            return successes + failures;
        }
    }
}
