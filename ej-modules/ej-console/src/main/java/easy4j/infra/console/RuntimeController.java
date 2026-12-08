package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.UMapping;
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

/**
 * 可选模块的只读状态接口，未引入模块时不触发其初始化。
 */
@Slf4j
public class RuntimeController {
    @UMapping(url = "/api/quartz", method = MethodType.GET)
    public Map<String, Object> quartz() {
        return execute("Quartz", this::readQuartz);
    }

    /**
     * 从所属应用的调度器读取 Quartz 运行信息。
     *
     * @return Quartz 快照或不可用原因
     */
    private Map<String, Object> readQuartz() throws Exception {
        Class<?> type = optionalClass("easy4j.infra.quartz.Easy4jQzScheduler");
        Object scheduler = type == null ? null : Easy4j.currentApplicationContext().getBeanProvider(type).getIfAvailable();
        if (scheduler == null) {
            return unavailable("Quartz 调度器未启用");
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
        return Map.of("available", true, "scope", "当前 Scheduler", "records", records,
                "runningCount", running.size());
    }

    @UMapping(url = "/api/redis", method = MethodType.GET)
    public Map<String, Object> redis() {
        return execute("Redis", this::readRedis);
    }

    /**
     * 使用所属应用的连接工厂读取 Redis 运行信息。
     *
     * @return Redis 快照或不可用原因
     */
    private Map<String, Object> readRedis() throws Exception {
        Class<?> factoryType = optionalClass("org.springframework.data.redis.connection.RedisConnectionFactory");
        Object factory = factoryType == null ? null : Easy4j.currentApplicationContext().getBeanProvider(factoryType).getIfAvailable();
        if (factory == null) {
            return unavailable("Redis 连接未启用");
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
            return result;
        } finally {
            connectionType.getMethod("close").invoke(connection);
        }
    }

    @UMapping(url = "/api/rpc", method = MethodType.GET)
    public Map<String, Object> rpc() {
        return execute("RPC 注册中心", this::readRpc);
    }

    /**
     * 读取所属应用已注册的 RPC 集成组件信息。
     *
     * @return RPC 模块快照或不可用原因
     */
    private Map<String, Object> readRpc() throws Exception {
        Class<?> factory = optionalClass("easy4j.infra.rpc.integrated.IntegratedFactory");
        if (factory == null) {
            return unavailable("RPC 模块未安装");
        }
        Class<?> integration = optionalClass("easy4j.infra.rpc.integrated.spring.SpringIntegrated");
        if (integration == null || Easy4j.currentApplicationContext().getBeanNamesForType(integration).length == 0) {
            return unavailable("RPC 未启用");
        }
        Object config = factory.getMethod("getConfig").invoke(null);
        Object registerType = config.getClass().getMethod("getRegisterType").invoke(config);
        if (!"JDBC".equals(String.valueOf(registerType))) {
            return unavailable("当前注册中心不是 JDBC 类型");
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
        return Map.of("available", true, "scope", "RPC JDBC 注册库", "records", records,
                "limit", limit, "hasMore", hasMore);
    }

    private Class<?> optionalClass(String name) throws ClassNotFoundException {
        return ClassUtils.isPresent(name, getClass().getClassLoader())
                ? ClassUtils.forName(name, getClass().getClassLoader()) : null;
    }

    private Map<String, Object> unavailable(String message) {
        return Map.of("available", false, "message", message);
    }

    /**
     * 将查询失败作为模块状态返回，详细异常仅写入服务端日志。
     */
    private Map<String, Object> execute(String module, Query query) {
        try {
            return query.run();
        } catch (Exception e) {
            log.warn("查询{}失败", module, e);
            return unavailable(module + "查询失败，请检查服务端日志");
        }
    }

    @FunctionalInterface
    private interface Query {
        Map<String, Object> run() throws Exception;
    }
}
