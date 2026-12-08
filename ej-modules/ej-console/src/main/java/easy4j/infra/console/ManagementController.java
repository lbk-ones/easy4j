package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.UParam;
import easy4j.infra.common.utils.servletmvc.UMapping;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.util.ClassUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    public Map<String, Object> datasources() {
        try {
            // 从当前请求绑定的应用读取数据源。
            DataSource source = Easy4j.currentApplicationContext().getBean(DataSource.class);
            if (!(source instanceof AbstractRoutingDataSource routing)) {
                return unavailable("多数据源未启用");
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            rows.add(Map.of("name", "默认数据源", "type", routing.getResolvedDefaultDataSource().getClass().getSimpleName()));
            routing.getResolvedDataSources().forEach((key, value) -> rows.add(Map.of("name", String.valueOf(key), "type", value.getClass().getSimpleName())));
            return Map.of("available", true, "scope", "当前应用已注册数据源", "records", rows);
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
    public Map<String, Object> metrics(@UParam("name") String requested, @UParam String page) {
        try {
            String registryName = "io.micrometer.core.instrument.MeterRegistry";
            if (!installed("easy4j.infra.actuator.MetricsProvider") || !hasBean(registryName)) {
                return unavailable("指标模块或指标注册表未启用");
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
            meters.sort(java.util.Comparator.comparing(meter -> {
                try { return String.valueOf(meterType.getMethod("getId").invoke(meter)); }
                catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
            }));
            int pageNo = page == null ? 1 : Integer.parseInt(page);
            if (pageNo < 1 || pageNo > 100000) throw new IllegalArgumentException("页码无效");
            int limit = 10;
            Map<String, List<Object>> groupedMeters = new java.util.TreeMap<>();
            for (Object meter : meters) {
                Object id = meterType.getMethod("getId").invoke(meter);
                String name = (String) meterIdType.getMethod("getName").invoke(id);
                if (requested != null && !requested.isBlank() && !name.contains(requested.trim())) continue;
                // 以第一个点之前的名称作为分组前缀，先分组再分页。
                int separator = name.indexOf('.');
                String prefix = separator > 0 ? name.substring(0, separator) : name;
                groupedMeters.computeIfAbsent(prefix, key -> new ArrayList<>()).add(meter);
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            List<Map<String, Object>> groups = new ArrayList<>();
            int start = (int) Math.min((long) (pageNo - 1) * limit, groupedMeters.size());
            List<String> prefixes = new ArrayList<>(groupedMeters.keySet());
            for (String prefix : prefixes.subList(start, Math.min(start + limit, prefixes.size()))) {
            List<Map<String, Object>> groupRows = new ArrayList<>();
            for (Object meter : groupedMeters.get(prefix)) {
                Object id = meterType.getMethod("getId").invoke(meter);
                String name = (String) meterIdType.getMethod("getName").invoke(id);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", name);
                row.put("type", String.valueOf(meterIdType.getMethod("getType").invoke(id)));
                row.put("description", meterIdType.getMethod("getDescription").invoke(id));
                row.put("unit", meterIdType.getMethod("getBaseUnit").invoke(id));
                // 展示 id 标签值以区分同名指标，其他标签仍只展示名称。
                List<?> tags = (List<?>) meterIdType.getMethod("getTags").invoke(id);
                Class<?> tagType = ClassUtils.resolveClassName("io.micrometer.core.instrument.Tag", getClass().getClassLoader());
                List<String> tagNames = new ArrayList<>();
                for (Object tag : tags) {
                    String key = String.valueOf(tagType.getMethod("getKey").invoke(tag));
                    String value = "id".equals(key) ? String.valueOf(tagType.getMethod("getValue").invoke(tag)) : null;
                    tagNames.add(value == null ? key : key + "：" + value);
                }
                row.put("tags", tagNames);
                List<Map<String, Object>> values = new ArrayList<>();
                Iterable<?> measurements = (Iterable<?>) meterType.getMethod("measure").invoke(meter);
                for (Object measurement : measurements) {
                    double value = ((Number) measurementType.getMethod("getValue").invoke(measurement)).doubleValue();
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("statistic", String.valueOf(measurementType.getMethod("getStatistic").invoke(measurement)));
                    item.put("value", Double.isFinite(value) ? value : null);
                    values.add(item);
                }
                row.put("measurements", values);
                rows.add(row);
                groupRows.add(row);
            }
            groups.add(Map.of("prefix", prefix, "records", groupRows));
            }
            boolean hasMore = start + limit < prefixes.size();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("available", true);
            result.put("scope", "当前应用指标注册表");
            result.put("summary", summary);
            result.put("records", rows);
            result.put("groups", groups);
            result.put("totalGroups", prefixes.size());
            result.put("limit", limit);
            result.put("hasMore", hasMore);
            result.put("page", pageNo);
            // 系统快照与注册表使用不同的数据源，单独失败时仍保留指标列表。
            try {
                String providerName = "easy4j.infra.actuator.MetricsProvider";
                if (hasBean(providerName)) {
                    Class<?> providerType = ClassUtils.resolveClassName(providerName, getClass().getClassLoader());
                    Object provider = Easy4j.currentApplicationContext().getBean(providerType);
                    result.put("systemMetrics", providerType.getMethod("getSystemMetrics").invoke(provider));
                }
            } catch (Exception e) {
                log.debug("读取系统指标快照失败", e);
                result.put("systemMetricsUnavailable", true);
            }
            return result;
        } catch (Exception e) {
            return failed("指标", e);
        }
    }

    @UMapping(url = "/api/security", method = MethodType.GET)
    public Map<String, Object> security(@UParam String kind) {
        try {
            if (!hasBean("easy4j.module.sauth.core.SecurityService")) {
                return unavailable("认证模块未启用");
            }
            boolean sessions = "sessions".equals(kind);
            if (sessions && hasBean("easy4j.module.sauth.session.RedisSessionStrategy")) {
                return unavailable("当前使用 Redis 会话存储，暂不支持会话列表");
            }
            String sql = sessions
                    ? "select session_id, username, user_id, ip, is_invalid, create_time, last_update_time from sys_security_session order by session_id desc"
                    : "select user_id, username, username_cn, nick_name, is_enabled, is_deleted from sys_security_user order by user_id desc";
            return query(sql, sessions ? "数据库会话" : "数据库用户");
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
    public Map<String, Object> flyway() {
        try {
            String typeName = "org.flywaydb.core.Flyway";
            if (!Boolean.parseBoolean(Easy4j.getProperty("easy4j.flyway-enable")) || !hasBean(typeName)) {
                return unavailable("Flyway 未启用");
            }
            Class<?> type = ClassUtils.resolveClassName(typeName, getClass().getClassLoader());
            Class<?> service = ClassUtils.resolveClassName("org.flywaydb.core.api.MigrationInfoService", getClass().getClassLoader());
            Class<?> info = ClassUtils.resolveClassName("org.flywaydb.core.api.MigrationInfo", getClass().getClassLoader());
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Object flyway : Easy4j.currentApplicationContext().getBeansOfType(type).values()) {
                Object infos = service.getMethod("all").invoke(type.getMethod("info").invoke(flyway));
                int length = java.lang.reflect.Array.getLength(infos);
                for (int i = 0; i < length; i++) {
                    Object migration = java.lang.reflect.Array.get(infos, i);
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (String field : List.of("Version", "Description", "Type", "State", "Script", "InstalledOn", "ExecutionTime")) {
                        Object value = info.getMethod("get" + field).invoke(migration);
                        row.put(Character.toLowerCase(field.charAt(0)) + field.substring(1), value == null || value instanceof Number || value instanceof java.util.Date ? value : String.valueOf(value));
                    }
                    rows.add(row);
                    if (rows.size() > limit()) break;
                }
                if (rows.size() > limit()) break;
            }
            return snapshot("当前 Flyway 迁移记录", rows, limit());
        } catch (Exception e) {
            return failed("Flyway", e);
        }
    }

    /**
     * 通过所属应用的数据源执行已有的只读查询并封装结果。
     *
     * @param sql 待执行的只读查询语句
     * @param scope 返回给控制台的查询范围说明
     * @return 控制台需要的查询结果和作用域说明
     */
    private Map<String, Object> query(String sql, String scope) throws Exception {
        int limit = limit();
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection connection = Easy4j.currentApplicationContext().getBean(DataSource.class).getConnection(); Statement statement = connection.createStatement()) {
            statement.setMaxRows(limit + 1);
            statement.setQueryTimeout(5);
            try (ResultSet result = statement.executeQuery(sql)) {
                int count = result.getMetaData().getColumnCount();
                while (result.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= count; i++) row.put(result.getMetaData().getColumnLabel(i).toLowerCase(), result.getObject(i));
                    rows.add(row);
                }
            }
        }
        return snapshot(scope, rows, limit);
    }

    private int limit() {
        return Math.min(200, Math.max(1, Easy4j.getEjSysProperties().getConsole().getMaxPageSize()));
    }

    private Map<String, Object> snapshot(String scope, List<Map<String, Object>> rows, int limit) {
        boolean hasMore = rows.size() > limit;
        if (hasMore) rows.remove(rows.size() - 1);
        return Map.of("available", true, "scope", scope, "records", rows, "limit", limit, "hasMore", hasMore);
    }

    private Map<String, Object> unavailable(String message) {
        return Map.of("available", false, "message", message);
    }

    private Map<String, Object> failed(String module, Exception exception) {
        log.warn("查询{}失败", module, exception);
        return unavailable(module + "查询失败，请检查服务端日志");
    }
}
