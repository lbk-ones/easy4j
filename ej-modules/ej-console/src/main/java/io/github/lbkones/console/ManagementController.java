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
package io.github.lbkones.console;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.UParam;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.util.ClassUtils;

import javax.sql.DataSource;
import java.lang.reflect.Array;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Date;
import java.util.Objects;
import java.util.TreeMap;

import static io.github.lbkones.console.ConsoleResponses.*;

/**
 * 运维模块的只读快照，不返回连接凭据、会话令牌和用户密码。
 */
@Slf4j
public class ManagementController {
    static boolean installed(String name) {
        return ClassUtils.isPresent(name, ManagementController.class.getClassLoader());
    }

    /**
     * 检查指定类型是否已安装并在当前控制台所属上下文中注册。
     *
     * @param name 待检测 Bean 类型的全限定类名
     * @return 当前应用可找到对应 Bean 时返回 {@code true}
     */
    static boolean hasBean(String name) {
        return installed(name) && Easy4j.currentApplicationContext() != null
                && Easy4j.currentApplicationContext().getBeanNamesForType(ClassUtils.resolveClassName(name, ManagementController.class.getClassLoader())).length > 0;
    }

    /**
     * 读取所属应用的路由数据源清单，返回数据源名称和实现类型。
     *
     * @return 控制台数据源查询结果或不可用原因
     */
    @UMapping(url = "/api/datasources", method = MethodType.GET)
    public Snapshot<DataSourceItem> datasources() {
        try {
            // 从当前请求绑定的应用读取数据源。
            DataSource source = Easy4j.currentApplicationContext().getBean(DataSource.class);
            if (!(source instanceof AbstractRoutingDataSource routing)) {
                return unavailable("多数据源未启用");
            }
            List<DataSourceItem> rows = new ArrayList<>();
            rows.add(new DataSourceItem("默认数据源", routing.getResolvedDefaultDataSource().getClass().getSimpleName()));
            routing.getResolvedDataSources().forEach((key, value) -> rows.add(new DataSourceItem(String.valueOf(key), value.getClass().getSimpleName())));
            return new Snapshot<>(true, null, "当前应用已注册数据源", rows, null, null, null);
        } catch (Exception e) {
            return failed("数据源", e);
        }
    }

    /**
     * 从所属应用的 MeterRegistry 分页读取指定指标。
     *
     * @param requested 希望读取的指标名称
     * @param page 要读取的页码
     * @return 指标快照或不可用原因
     */
    @UMapping(url = "/api/metrics", method = MethodType.GET)
    public Metrics metrics(@UParam("name") String requested, @UParam String page) {
        try {
            String registryName = "io.micrometer.core.instrument.MeterRegistry";
            if (!installed("io.github.lbkones.sactuator.MetricsProvider") || !hasBean(registryName)) {
                return metricsUnavailable("指标模块或指标注册表未启用");
            }
            Class<?> registryType = ClassUtils.resolveClassName(registryName, getClass().getClassLoader());
            Class<?> meterType = ClassUtils.resolveClassName("io.micrometer.core.instrument.Meter", getClass().getClassLoader());
            Class<?> meterIdType = ClassUtils.resolveClassName("io.micrometer.core.instrument.Meter$Id", getClass().getClassLoader());
            Class<?> measurementType = ClassUtils.resolveClassName("io.micrometer.core.instrument.Measurement", getClass().getClassLoader());
            Object registry = Easy4j.currentApplicationContext().getBean(registryType);
            List<?> meters = new ArrayList<>((List<?>) registryType.getMethod("getMeters").invoke(registry));
            // 汇总常用指标的所有标签维度，独立于下方列表的搜索条件与分页。
            Map<String, String> summaryMeters = Map.ofEntries(
                    Map.entry("jvm.memory.used|VALUE", "jvmMemoryUsed"),
                    Map.entry("jvm.threads.live|VALUE", "jvmThreadsLive"),
                    Map.entry("jvm.gc.pause|COUNT", "jvmGcCount"),
                    Map.entry("http.server.requests|COUNT", "httpRequests"),
                    Map.entry("http.server.requests|TOTAL_TIME", "httpTotalTime"),
                    Map.entry("executor.active|VALUE", "executorActive"),
                    Map.entry("executor.queued|VALUE", "executorQueued"),
                    Map.entry("executor.completed|COUNT", "executorCompleted"),
                    Map.entry("process.uptime|VALUE", "processUptime"),
                    Map.entry("tasks.scheduled.execution|COUNT", "tasksScheduled"),
                    Map.entry("tomcat.sessions.active.current|VALUE", "tomcatSessions"),
                    Map.entry("tomcat.sessions.created|COUNT", "tomcatSessionsCreated"));
            Map<String, Double> summary = new LinkedHashMap<>();
            for (Object meter : meters) {
                Object meterId = meterType.getMethod("getId").invoke(meter);
                String meterName = (String) meterIdType.getMethod("getName").invoke(meterId);
                // 只读取指定指标，避免为首页卡片测量所有指标。
                if (summaryMeters.keySet().stream().noneMatch(key -> key.startsWith(meterName + "|"))) continue;
                for (Object measurement : (Iterable<?>) meterType.getMethod("measure").invoke(meter)) {
                    String statistic = String.valueOf(measurementType.getMethod("getStatistic").invoke(measurement));
                    String key = summaryMeters.get(meterName + "|" + statistic);
                    double value = ((Number) measurementType.getMethod("getValue").invoke(measurement)).doubleValue();
                    if (key != null && Double.isFinite(value) && value >= 0) summary.merge(key, value, Double::sum);
                }
            }
            // 稳定排序，避免翻页时因注册表遍历顺序变化而重复或漏掉指标。
            meters.sort(Comparator.comparing(meter -> {
                try { return String.valueOf(meterType.getMethod("getId").invoke(meter)); }
                catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
            }));
            int pageNo = page == null ? 1 : Integer.parseInt(page);
            if (pageNo < 1 || pageNo > 100000) throw new IllegalArgumentException("页码无效");
            int limit = 10;
            Map<String, List<Object>> groupedMeters = new TreeMap<>();
            for (Object meter : meters) {
                Object id = meterType.getMethod("getId").invoke(meter);
                String name = (String) meterIdType.getMethod("getName").invoke(id);
                if (requested != null && !requested.isBlank() && !name.contains(requested.trim())) continue;
                // 以第一个点之前的名称作为分组前缀，先分组再分页。
                int separator = name.indexOf('.');
                String prefix = separator > 0 ? name.substring(0, separator) : name;
                groupedMeters.computeIfAbsent(prefix, key -> new ArrayList<>()).add(meter);
            }
            List<Meter> rows = new ArrayList<>();
            List<MeterGroup> groups = new ArrayList<>();
            int start = (int) Math.min((long) (pageNo - 1) * limit, groupedMeters.size());
            List<String> prefixes = new ArrayList<>(groupedMeters.keySet());
            for (String prefix : prefixes.subList(start, Math.min(start + limit, prefixes.size()))) {
                List<Meter> groupRows = new ArrayList<>();
                for (Object meter : groupedMeters.get(prefix)) {
                    Object id = meterType.getMethod("getId").invoke(meter);
                    String name = (String) meterIdType.getMethod("getName").invoke(id);
                    String type = String.valueOf(meterIdType.getMethod("getType").invoke(id));
                    String description = (String) meterIdType.getMethod("getDescription").invoke(id);
                    String unit = (String) meterIdType.getMethod("getBaseUnit").invoke(id);
                    // 展示 id 标签值以区分同名指标，其他标签仍只展示名称。
                    List<?> tags = (List<?>) meterIdType.getMethod("getTags").invoke(id);
                    Class<?> tagType = ClassUtils.resolveClassName("io.micrometer.core.instrument.Tag", getClass().getClassLoader());
                    List<String> tagNames = new ArrayList<>();
                    for (Object tag : tags) {
                        String key = String.valueOf(tagType.getMethod("getKey").invoke(tag));
                        String value = "id".equals(key) ? String.valueOf(tagType.getMethod("getValue").invoke(tag)) : null;
                        tagNames.add(value == null ? key : key + "：" + value);
                    }
                    List<Measurement> values = new ArrayList<>();
                    Iterable<?> measurements = (Iterable<?>) meterType.getMethod("measure").invoke(meter);
                    for (Object measurement : measurements) {
                        double value = ((Number) measurementType.getMethod("getValue").invoke(measurement)).doubleValue();
                        String statistic = String.valueOf(measurementType.getMethod("getStatistic").invoke(measurement));
                        values.add(new Measurement(statistic, Double.isFinite(value) ? value : null));
                    }
                    var row = new Meter(name, type, description, unit, tagNames, values);
                    rows.add(row);
                    groupRows.add(row);
                }
                groups.add(new MeterGroup(prefix, groupRows));
            }
            boolean hasMore = start + limit < prefixes.size();
            Object systemMetrics = null;
            Boolean systemMetricsUnavailable = null;
            // 系统快照与注册表使用不同的数据源，单独失败时仍保留指标列表。
            try {
                String providerName = "io.github.lbkones.sactuator.MetricsProvider";
                if (hasBean(providerName)) {
                    Class<?> providerType = ClassUtils.resolveClassName(providerName, getClass().getClassLoader());
                    Object provider = Easy4j.currentApplicationContext().getBean(providerType);
                    systemMetrics = providerType.getMethod("getSystemMetrics").invoke(provider);
                }
            } catch (Exception e) {
                log.debug("读取系统指标快照失败", e);
                systemMetricsUnavailable = true;
            }
            return new Metrics(true, null, "当前应用指标注册表", summary, rows, groups,
                    prefixes.size(), limit, hasMore, pageNo, systemMetrics, systemMetricsUnavailable);
        } catch (Exception e) {
            log.warn("查询指标失败", e);
            return metricsUnavailable("指标查询失败，请检查服务端日志");
        }
    }

    /**
     * 仅在认证模块使用对应数据表时查询用户或会话，避免展示切换存储前的历史记录。
     *
     * @param kind 为 sessions 时查询会话，其余取值查询用户
     * @return 权限模块列表快照或不可用原因
     */
    @UMapping(url = "/api/security", method = MethodType.GET)
    public Snapshot<?> security(@UParam String kind) {
        try {
            if (!hasBean("io.github.lbkones.sauth.core.SecurityService")) {
                return unavailable("认证模块未启用");
            }
            boolean sessions = "sessions".equals(kind);
            if (!sessions && hasBean("io.github.lbkones.sauth.core.loaduser.FixedAccounts")) {
                return unavailable("当前使用固定账号列表，未使用数据库用户表");
            }
            if (sessions && hasBean("io.github.lbkones.sauth.session.JvmMemorySessionStrategy")) {
                return unavailable("当前使用 JVM 内存会话，暂不支持会话列表");
            }
            if (sessions && hasBean("io.github.lbkones.sauth.session.RedisSessionStrategy")) {
                return unavailable("当前使用 Redis 会话存储，暂不支持会话列表");
            }
            if (sessions) {
                return query("select session_id, username, user_id, ip, is_invalid, create_time, last_update_time "
                                + "from sys_sec_session order by session_id desc", "数据库会话",
                        row -> new Session(row.getObject(1, Long.class), row.getString(2), row.getObject(3, Long.class),
                                row.getString(4), row.getObject(5, Integer.class), row.getTimestamp(6), row.getTimestamp(7)));
            }
            return query("select user_id, username, username_cn, nick_name, is_enabled, is_deleted "
                            + "from sys_sec_user order by user_id desc", "数据库用户",
                    row -> new User(row.getObject(1, Long.class), row.getString(2), row.getString(3),
                            row.getString(4), row.getObject(5, Boolean.class), row.getObject(6, Integer.class)));
        } catch (Exception e) {
            return failed("权限", e);
        }
    }

    /**
     * 检查当前应用的 Flyway 是否启用，并读取已注册的 Flyway 配置和迁移状态。
     *
     * @return Flyway 查询结果或不可用原因
     */
    @UMapping(url = "/api/flyway", method = MethodType.GET)
    public Snapshot<Migration> flyway() {
        try {
            String typeName = "org.flywaydb.core.Flyway";
            if (!Boolean.parseBoolean(Easy4j.getProperty("easy4j.flyway-enable")) || !hasBean(typeName)) {
                return unavailable("Flyway 未启用");
            }
            Class<?> type = ClassUtils.resolveClassName(typeName, getClass().getClassLoader());
            Class<?> service = ClassUtils.resolveClassName("org.flywaydb.core.api.MigrationInfoService", getClass().getClassLoader());
            Class<?> info = ClassUtils.resolveClassName("org.flywaydb.core.api.MigrationInfo", getClass().getClassLoader());
            List<Migration> rows = new ArrayList<>();
            /*
             * 同一快照中的所有迁移记录使用同一上限，下一次查询重新读取配置。
             */
            int limit = limit();
            for (Object flyway : Easy4j.currentApplicationContext().getBeansOfType(type).values()) {
                Object infos = service.getMethod("all").invoke(type.getMethod("info").invoke(flyway));
                int length = Array.getLength(infos);
                for (int i = 0; i < length; i++) {
                    Object migration = Array.get(infos, i);
                    rows.add(new Migration(Objects.toString(info.getMethod("getVersion").invoke(migration), null),
                            (String) info.getMethod("getDescription").invoke(migration),
                            Objects.toString(info.getMethod("getType").invoke(migration), null),
                            Objects.toString(info.getMethod("getState").invoke(migration), null),
                            (String) info.getMethod("getScript").invoke(migration),
                            (Date) info.getMethod("getInstalledOn").invoke(migration),
                            (Number) info.getMethod("getExecutionTime").invoke(migration)));
                    if (rows.size() > limit) break;
                }
                if (rows.size() > limit) break;
            }
            return snapshot("当前 Flyway 迁移记录", rows, limit);
        } catch (Exception e) {
            return failed("Flyway", e);
        }
    }

    /**
     * 通过所属应用的数据源执行已有的只读查询并封装结果。
     *
     * @param sql 待执行的只读查询语句
     * @param scope 返回给控制台的查询范围说明
     * @param mapper 将当前结果集行映射为页面记录的函数
     * @param <T> 查询生成的记录类型
     * @return 控制台需要的查询结果和作用域说明
     * @throws SQLException 获取连接、查询或转换查询结果失败
     */
    private <T> Snapshot<T> query(String sql, String scope, RowMapper<T> mapper) throws SQLException {
        int limit = limit();
        List<T> rows = new ArrayList<>();
        try (Connection connection = Easy4j.currentApplicationContext().getBean(DataSource.class).getConnection(); Statement statement = connection.createStatement()) {
            statement.setMaxRows(limit + 1);
            statement.setQueryTimeout(5);
            try (ResultSet result = statement.executeQuery(sql)) {
                while (result.next()) {
                    rows.add(mapper.read(result));
                }
            }
        }
        return snapshot(scope, rows, limit);
    }

    /**
     * 读取当前应用的控制台查询上限。
     *
     * @return 限制在 1 至 200 之间的每页条数
     */
    private int limit() {
        return Math.min(200, Math.max(1, Easy4j.getConsoleProperties().getMaxPageSize()));
    }

    /**
     * 使用额外读取的一条记录判断是否还有数据。
     *
     * @param scope 数据范围说明
     * @param rows 允许截除最后一条探测记录的列表
     * @param limit 本次返回的最大记录数
     * @param <T> 列表项类型
     * @return 已限制记录数的列表快照
     */
    private <T> Snapshot<T> snapshot(String scope, List<T> rows, int limit) {
        boolean hasMore = rows.size() > limit;
        if (hasMore) rows.remove(rows.size() - 1);
        return new Snapshot<>(true, null, scope, rows, limit, hasMore, null);
    }

    /**
     * 将列表模块的不可用状态返回给客户端。
     *
     * @param message 可以公开的错误说明
     * @param <T> 正常情况下的列表项类型
     * @return 仅包含状态和原因的快照
     */
    private <T> Snapshot<T> unavailable(String message) {
        return new Snapshot<>(false, message, null, null, null, null, null);
    }

    /**
     * 在服务端保留模块查询异常，并生成可公开的响应。
     *
     * @param module 查询失败的模块
     * @param exception 原始查询异常
     * @param <T> 正常情况下的列表项类型
     * @return 仅包含状态和原因的快照
     */
    private <T> Snapshot<T> failed(String module, Exception exception) {
        log.warn("查询{}失败", module, exception);
        return unavailable(module + "查询失败，请检查服务端日志");
    }

    /**
     * 创建指标注册表不可用时的响应。
     *
     * @param message 页面提示
     * @return 不包含指标数据的状态
     */
    private Metrics metricsUnavailable(String message) {
        return new Metrics(false, message, null, null, null, null, null, null, null, null, null, null);
    }

    /**
     * 在只读查询中映射当前 JDBC 结果行。
     *
     * @param <T> 页面记录类型
     */
    @FunctionalInterface
    private interface RowMapper<T> {
        /**
         * 读取当前行需要公开的字段。
         *
         * @param result 已移动到当前行的结果集
         * @return 当前行对应的页面记录
         * @throws SQLException 字段读取或转换失败
         */
        T read(ResultSet result) throws SQLException;
    }
}
