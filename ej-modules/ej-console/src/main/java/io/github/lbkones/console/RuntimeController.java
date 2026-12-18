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

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import org.springframework.util.ClassUtils;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.Properties;

import static io.github.lbkones.console.ConsoleResponses.*;

/**
 * 可选模块的只读状态接口，未引入模块时不触发其初始化。
 */
@Slf4j
public class RuntimeController {
    /**
     * 模块清单和运行状态均通过 RPC 自身的集成入口识别依赖。
     * 公共注册中心也可单独供调度节点使用，仅存在其 JDBC 实现不能说明已安装 RPC。
     */
    static final String RPC_FACTORY = "io.github.lbkones.rpc.integrated.IntegratedFactory";

    /**
     * 读取当前应用的 Quartz 任务及运行数量。
     *
     * @return 调度器快照或不可用原因
     */
    @UMapping(url = "/api/schedule", method = MethodType.GET)
    public Snapshot<Job> schedule() {
        return execute("Schedule", this::readSchedule, RuntimeController::unavailable);
    }

    /**
     * 从所属应用的调度器读取 Quartz 运行信息。
     *
     * @return Quartz 快照或不可用原因
     */
    private Snapshot<Job> readSchedule() throws Exception {
        Class<?> type = optionalClass("io.github.lbkones.schedule.Easy4jScheduler");
        Object scheduler = type == null ? null : Easy4j.currentApplicationContext().getBeanProvider(type).getIfAvailable();
        if (scheduler == null) {
            return unavailable("Quartz 调度器未启用");
        }
        List<?> jobs = (List<?>) type.getMethod("getAllJobs").invoke(scheduler);
        List<?> running = (List<?>) type.getMethod("getRunningJobs").invoke(scheduler);
        List<Job> records = new ArrayList<>();
        for (Object job : jobs) {
            // JobDataMap 可能包含业务密钥，列表只返回明确需要的字段。
            Class<?> jobType = job.getClass();
            records.add(new Job((String) jobType.getMethod("getJobName").invoke(job),
                    (String) jobType.getMethod("getJobGroup").invoke(job),
                    Objects.toString(jobType.getMethod("getStatus").invoke(job), null),
                    (String) jobType.getMethod("getCronTab").invoke(job),
                    (Date) jobType.getMethod("getNextState").invoke(job)));
        }
        return new Snapshot<>(true, null, "当前 Scheduler", records, null, null, running.size());
    }

    /**
     * 获取 Redis 连接响应及当前账号可读取的运行指标。
     *
     * @return Redis 状态或不可用原因
     */
    @UMapping(url = "/api/redis", method = MethodType.GET)
    public Redis redis() {
        return execute("Redis", this::readRedis, RuntimeController::redisUnavailable);
    }

    /**
     * 使用所属应用的连接工厂读取 Redis 运行信息。
     *
     * @return Redis 快照或不可用原因
     */
    private Redis readRedis() throws Exception {
        Class<?> factoryType = optionalClass("org.springframework.data.redis.connection.RedisConnectionFactory");
        Object factory = factoryType == null ? null : Easy4j.currentApplicationContext().getBeanProvider(factoryType).getIfAvailable();
        if (factory == null) {
            return redisUnavailable("Redis 连接未启用");
        }
        Class<?> connectionType = optionalClass("org.springframework.data.redis.connection.RedisConnection");
        Object connection = factoryType.getMethod("getConnection").invoke(factory);
        long started = System.nanoTime();
        try {
            String pong = (String) connectionType.getMethod("ping").invoke(connection);
            long elapsed = (System.nanoTime() - started) / 1_000_000;
            String observedAt = Instant.now().toString();
            RedisMetrics metrics = null;
            Boolean metricsUnavailable = null;
            try {
                Object commands = connectionType.getMethod("serverCommands").invoke(connection);
                Class<?> serverType = optionalClass("org.springframework.data.redis.connection.RedisServerCommands");
                Properties info = (Properties) serverType.getMethod("info").invoke(commands);
                if (info == null) {
                    info = new Properties();
                }
                metrics = new RedisMetrics(info.getProperty("used_memory"), info.getProperty("maxmemory"),
                        info.getProperty("connected_clients"), info.getProperty("keyspace_hits"),
                        info.getProperty("keyspace_misses"), info.getProperty("evicted_keys"));
            } catch (Exception e) {
                /*
                 * INFO 权限受限时保留 PING 结果，并标明统计不可用。
                 */
                log.debug("Redis 指标不可用", e);
                metricsUnavailable = true;
            }
            return new Redis(true, null, "当前应用连接", pong, elapsed, observedAt, metrics, metricsUnavailable);
        } finally {
            connectionType.getMethod("close").invoke(connection);
        }
    }

    /**
     * 获取 RPC JDBC 注册库的列表快照。
     *
     * @return 注册项列表或不可用原因
     */
    @UMapping(url = "/api/rpc", method = MethodType.GET)
    public Snapshot<RegistryEntry> rpc() {
        return execute("RPC 注册中心", this::readRpc, RuntimeController::unavailable);
    }

    /**
     * 从所属应用的 JDBC 注册库读取 RPC 条目。只展示路径、类型和更新时间，查询后归还连接。
     *
     * @return RPC 模块快照或不可用原因
     * @throws Exception 可选组件反射、连接获取或查询失败，由外层转换为不可用状态
     */
    private Snapshot<RegistryEntry> readRpc() throws Exception {
        Class<?> factory = optionalClass(RPC_FACTORY);
        if (factory == null) {
            return unavailable("RPC 模块未安装");
        }
        Class<?> integration = optionalClass("io.github.lbkones.rpc.integrated.spring.SpringIntegrated");
        if (integration == null || Easy4j.currentApplicationContext().getBeanNamesForType(integration).length == 0) {
            return unavailable("RPC 未启用");
        }
        Object config = factory.getMethod("getConfig").invoke(null);
        Object registerType = config.getClass().getMethod("getRegisterType").invoke(config);
        if (!"JDBC".equals(String.valueOf(registerType))) {
            return unavailable("当前注册中心不是 JDBC 类型");
        }
        /*
         * 交由 RPC 按当前应用配置选择独立注册库或容器数据源。
         * 通过同一个适配器借还连接，避免控制台绑定注册中心后端的具体类名。
         */
        Object jdbc = factory.getMethod("getRegistryJdbc").invoke(null);
        Class<?> type = jdbc.getClass();
        List<RegistryEntry> records = new ArrayList<>();
        int limit = Math.min(200, Math.max(1, Easy4j.getEjSysProperties().getConsole().getMaxPageSize()));
        Connection connection = (Connection) type.getMethod("getConnection").invoke(jdbc);
        try (Statement statement = connection.createStatement()) {
            statement.setMaxRows(limit + 1);
            statement.setQueryTimeout(5);
            /*
             * 共用注册表时先排除 ej-registry 的业务节点和停发策略，
             * 避免 调度工作节点挤占分页额度。保留原 RPC 的自定义注册路径。
             */
            String sql = "select data_key, data_type, last_update_date from " + SysConstant.JDBC_REGISTRY_TABLE
                    + " where data_key not like '" + SysConstant.REGISTRY_NODE_ROOT + "%'";
            try (ResultSet result = statement.executeQuery(sql)) {
                while (result.next()) {
                    records.add(new RegistryEntry(result.getString(1), result.getString(2), result.getTimestamp(3)));
                }
            }
        } finally {
            type.getMethod("releaseConnection", Connection.class).invoke(jdbc, connection);
        }
        boolean hasMore = records.size() > limit;
        if (hasMore) {
            records.remove(records.size() - 1);
        }
        return new Snapshot<>(true, null, "RPC JDBC 注册库", records, limit, hasMore, null);
    }

    private Class<?> optionalClass(String name) throws ClassNotFoundException {
        return ClassUtils.isPresent(name, getClass().getClassLoader())
                ? ClassUtils.forName(name, getClass().getClassLoader()) : null;
    }

    /**
     * 创建列表接口的失败响应。
     *
     * @param message 页面提示
     * @param <T> 列表项类型
     * @return 仅包含状态和原因的快照
     */
    private static <T> Snapshot<T> unavailable(String message) {
        return new Snapshot<>(false, message, null, null, null, null, null);
    }

    /**
     * 创建 Redis 接口的失败响应。
     *
     * @param message 页面提示
     * @return 仅包含状态和原因的 Redis 状态
     */
    private static Redis redisUnavailable(String message) {
        return new Redis(false, message, null, null, null, null, null, null);
    }

    /**
     * 将查询失败作为模块状态返回，详细异常仅写入服务端日志。
     *
     * @param module 查询模块，用于生成日志和提示
     * @param query 正常查询函数
     * @param unavailable 根据提示生成同类型的错误响应
     * @param <T> 模块响应类型
     * @return 模块快照或不可用原因
     */
    private <T> T execute(String module, Query<T> query, Function<String, T> unavailable) {
        try {
            return query.run();
        } catch (Exception e) {
            log.warn("查询{}失败", module, e);
            return unavailable.apply(module + "查询失败，请检查服务端日志");
        }
    }

    /**
     * 保存可以抛出底层异常的只读查询。
     *
     * @param <T> 查询输出类型
     */
    @FunctionalInterface
    private interface Query<T> {
        /**
         * 读取一次模块状态，资源由具体查询释放。
         *
         * @return 当前模块的快照
         * @throws Exception 调用模块接口或读取持久数据失败
         */
        T run() throws Exception;
    }
}
