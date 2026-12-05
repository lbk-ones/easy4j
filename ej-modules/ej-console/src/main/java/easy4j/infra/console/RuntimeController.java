package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.ServletHandler;
import easy4j.infra.common.utils.servletmvc.UrlMap;
import org.springframework.util.ClassUtils;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** 可选模块的只读状态接口，未引入模块时不触发其初始化。 */
@Slf4j
public class RuntimeController {
    @UrlMap(url = "/api/quartz", method = MethodType.GET)
    public void quartz(ServletHandler handler) {
        execute(handler, "Quartz", () -> readQuartz(handler));
    }

    private void readQuartz(ServletHandler handler) throws Exception {
        Class<?> type = optionalClass("easy4j.infra.quartz.Easy4jQzScheduler");
        Object scheduler = type == null ? null : Easy4j.applicationContext.getBeanProvider(type).getIfAvailable();
        if (scheduler == null) {
            unavailable(handler, "Quartz 调度器未启用");
            return;
        }
        List<?> jobs = (List<?>) type.getMethod("getAllJobs").invoke(scheduler);
        List<?> running = (List<?>) type.getMethod("getRunningJobs").invoke(scheduler);
        List<Map<String, Object>> records = new ArrayList<>();
        for (Object job : jobs) {
            // JobDataMap 可能包含业务密钥，列表只返回明确需要的字段。
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", job.getClass().getMethod("getJobName").invoke(job));
            row.put("group", job.getClass().getMethod("getJobGroup").invoke(job));
            row.put("status", job.getClass().getMethod("getStatus").invoke(job));
            row.put("cron", job.getClass().getMethod("getCronTab").invoke(job));
            row.put("nextFireTime", job.getClass().getMethod("getNextState").invoke(job));
            records.add(row);
        }
        handler.responseJson(Map.of("available", true, "scope", "当前 Scheduler", "records", records,
                "runningCount", running.size()));
    }

    @UrlMap(url = "/api/redis", method = MethodType.GET)
    public void redis(ServletHandler handler) {
        execute(handler, "Redis", () -> readRedis(handler));
    }

    private void readRedis(ServletHandler handler) throws Exception {
        Class<?> factoryType = optionalClass("org.springframework.data.redis.connection.RedisConnectionFactory");
        Object factory = factoryType == null ? null : Easy4j.applicationContext.getBeanProvider(factoryType).getIfAvailable();
        if (factory == null) {
            unavailable(handler, "Redis 连接未启用");
            return;
        }
        Class<?> connectionType = optionalClass("org.springframework.data.redis.connection.RedisConnection");
        Object connection = factoryType.getMethod("getConnection").invoke(factory);
        long started = System.nanoTime();
        try {
            Object pong = connectionType.getMethod("ping").invoke(connection);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("available", true);
            result.put("scope", "当前应用连接");
            result.put("reply", pong);
            result.put("elapsedMillis", (System.nanoTime() - started) / 1_000_000);
            result.put("observedAt", Instant.now().toString());
            try {
                Object commands = connectionType.getMethod("serverCommands").invoke(connection);
                Class<?> serverType = optionalClass("org.springframework.data.redis.connection.RedisServerCommands");
                Properties info = (Properties) serverType.getMethod("info").invoke(commands);
                Map<String, String> metrics = new LinkedHashMap<>();
                for (String key : List.of("used_memory", "maxmemory", "connected_clients",
                        "keyspace_hits", "keyspace_misses", "evicted_keys")) {
                    if (info != null && info.getProperty(key) != null) {
                        metrics.put(key, info.getProperty(key));
                    }
                }
                result.put("metrics", metrics);
            } catch (Exception e) {
                // INFO 权限受限时保留 PING 结果，并标明统计不可用。
                log.debug("Redis 指标不可用", e);
                result.put("metricsUnavailable", true);
            }
            handler.responseJson(result);
        } finally {
            connectionType.getMethod("close").invoke(connection);
        }
    }

    @UrlMap(url = "/api/rpc", method = MethodType.GET)
    public void rpc(ServletHandler handler) {
        execute(handler, "RPC 注册中心", () -> readRpc(handler));
    }

    private void readRpc(ServletHandler handler) throws Exception {
        Class<?> factory = optionalClass("easy4j.infra.rpc.integrated.IntegratedFactory");
        if (factory == null) {
            unavailable(handler, "RPC 模块未安装");
            return;
        }
        Class<?> integration = optionalClass("easy4j.infra.rpc.integrated.spring.SpringIntegrated");
        if (integration == null || Easy4j.applicationContext.getBeanNamesForType(integration).length == 0) {
            unavailable(handler, "RPC 未启用");
            return;
        }
        Object config = factory.getMethod("getConfig").invoke(null);
        Object registerType = config.getClass().getMethod("getRegisterType").invoke(config);
        if (!"JDBC".equals(String.valueOf(registerType))) {
            unavailable(handler, "当前注册中心不是 JDBC 类型");
            return;
        }
        Class<?> type = ClassUtils.forName("easy4j.infra.rpc.registry.jdbc.JdbcOperate", getClass().getClassLoader());
        Object jdbc = type.getConstructor().newInstance();
        Connection connection = (Connection) type.getMethod("getConnection").invoke(jdbc);
        List<Map<String, Object>> records = new ArrayList<>();
        int limit = Math.min(200, Math.max(1, Easy4j.getEjSysProperties().getConsole().getMaxPageSize()));
        try (Statement statement = connection.createStatement()) {
            statement.setMaxRows(limit + 1);
            statement.setQueryTimeout(5);
            try (ResultSet result = statement.executeQuery("select data_key, data_type, last_update_date from sys_e4j_jdbc_reg_data")) {
                while (result.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("key", result.getString(1));
                    row.put("type", result.getString(2));
                    row.put("lastUpdate", result.getTimestamp(3));
                    records.add(row);
                }
            }
        } finally {
            type.getMethod("releaseConnection", Connection.class).invoke(jdbc, connection);
        }
        boolean hasMore = records.size() > limit;
        if (hasMore) {
            records.remove(records.size() - 1);
        }
        handler.responseJson(Map.of("available", true, "scope", "RPC JDBC 注册库", "records", records,
                "limit", limit, "hasMore", hasMore));
    }

    private Class<?> optionalClass(String name) throws ClassNotFoundException {
        return ClassUtils.isPresent(name, getClass().getClassLoader())
                ? ClassUtils.forName(name, getClass().getClassLoader()) : null;
    }

    private void unavailable(ServletHandler handler, String message) {
        handler.responseJson(Map.of("available", false, "message", message));
    }

    /** 将查询失败作为模块状态返回，详细异常仅写入服务端日志。 */
    private void execute(ServletHandler handler, String module, Query query) {
        try {
            query.run();
        } catch (Exception e) {
            log.warn("查询{}失败", module, e);
            unavailable(handler, module + "查询失败，请检查服务端日志");
        }
    }

    @FunctionalInterface
    private interface Query {
        void run() throws Exception;
    }
}
