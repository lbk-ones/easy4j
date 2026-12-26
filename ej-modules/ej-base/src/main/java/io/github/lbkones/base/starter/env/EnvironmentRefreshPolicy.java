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
package io.github.lbkones.base.starter.env;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.env.OriginTrackedMapPropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 集中管理环境重建时保留的启动属性和 Spring Cloud 默认排除重绑定的类型。
 * 只通过本次环境关联的上下文判断刷新阶段，不缓存应用、连接或上一次的值。
 * 规则可由多个应用并发读取，普通业务配置仍由各处理器正常加载、校验和提交。
 */
public final class EnvironmentRefreshPolicy {

    /*
     * Spring Cloud 按类型名排除连接池，不能把这些类型当成需要过滤的配置键。
     * 仅作为低优先级默认值提供，避免基础模块加载可选连接池的类。
     */
    private static final String NEVER_REFRESHABLE = "spring.cloud.refresh.never-refreshable";
    public static final Map<String, Object> SPRING_CLOUD_DEFAULTS = Map.of(
            NEVER_REFRESHABLE, String.join(SP.COMMA,
                    "com.zaxxer.hikari.HikariDataSource",
                    "com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceWrapper"));

    /*
     * Druid 过滤器创建时读取的 JVM 日志开关。刷新时保留进程当前值。
     */
    private static final Map<String, String> DRUID_LOG_SETTINGS = Map.of(
            "druid.log.conn", SP.FALSE,
            "druid.log.stmt", SP.TRUE,
            "druid.log.stmt.executableSql", SP.TRUE,
            "druid.log.rs", SP.FALSE,
            "druid.log.conn.logError", SP.TRUE,
            "druid.log.stmt.logError", SP.TRUE);

    /*
     * Quartz 只在启动时探测表结构。应用显式覆盖和模块默认值分别保留。
     */
    public static final String QUARTZ_INITIALIZE_SCHEMA = "spring.quartz.jdbc.initialize-schema";
    public static final String QUARTZ_SCHEMA_NEVER = "never";
    private static final String QUARTZ_SCHEMA_ALWAYS = "always";

    /*
     * 使用完整的配置段匹配集合与子属性，避免误伤 spring.datasource-extra 等相似业务键。
     * 连接简写和原生属性必须同时保留，否则下一轮别名转换仍可能改变连接参数。
     */
    private static final Set<ConfigurationPropertyName> STARTUP_PROPERTIES = Stream.concat(Stream.of(
            "spring.datasource", "spring.h2.console", SysConstant.DB_URL_STR_NEW,
            "easy4j.druid-enable", "easy4j.dynamic-data-source", SysConstant.H2_ENABLE,
            SysConstant.H2_URL, SysConstant.H2_USER_NAME, SysConstant.H2_PASSWORD,
            NEVER_REFRESHABLE, QUARTZ_INITIALIZE_SCHEMA, "spring.quartz.job-store-type",
            "spring.quartz.auto-startup", "easy4j.schedule.role", SysConstant.DISABLED_DB_AUTO_DDL,
            SysConstant.DISABLED_ENV_INJECT, SysConstant.EASY4J_SCA_ENABLE,
            SysConstant.EASY4J_NACOS_DATA_IDS, SysConstant.EASY4J_NACOS_CONFIG_ENABLE,
            SysConstant.EASY4J_NACOS_DISCOVERY_ENABLE, SysConstant.EASY4J_NACOS_GROUP,
            SysConstant.EASY4J_NACOS_NAMESPACE, SysConstant.EASY4J_SCA_NACOS_URL,
            SysConstant.EASY4J_SCA_NACOS_USERNAME, SysConstant.EASY4J_SCA_NACOS_PASSWORD,
            SysConstant.EASY4J_SCA_NACOS_CONFIG_URL, SysConstant.EASY4J_SCA_NACOS_CONFIG_USERNAME,
            SysConstant.EASY4J_SCA_NACOS_CONFIG_PASSWORD, SysConstant.EASY4J_SCA_NACOS_CONFIG_GOURP,
            SysConstant.EASY4J_SCA_NACOS_CONFIG_NAMESPACE, SysConstant.EASY4J_SCA_FILE_EXTENSION,
            SysConstant.EASY4J_SCA_NACOS_DISCOVERY_URL, SysConstant.EASY4J_SCA_NACOS_DISCOVERY_USERNAME,
            SysConstant.EASY4J_SCA_NACOS_DISCOVERY_PASSWORD, SysConstant.EASY4J_SCA_NACOS_DISCOVERY_GROUP,
            SysConstant.EASY4J_SCA_NACOS_DISCOVERY_NAMESPACE, "spring.cloud.nacos", "spring.nacos",
            SysConstant.EASY4J_NACOS_AGGREGATION, "easy4j.knife4j-nacos-routers",
            "knife4j.enable-aggregation", "knife4j.nacos",
            "easy4j.logback", SysConstant.LOG_SAVE_PATH, SysConstant.EASY4J_LOG_PATH, "logging.config",
            SysConstant.EASY4J_SEATA_ENABLE, SysConstant.EASY4J_SEATA_TC_URL, SysConstant.EASY4J_SEATA_TX_GROUP,
            SysConstant.EASY4J_SEATA_GROUPLIST, SysConstant.EASY4J_SEATA_NACOS_URL,
            SysConstant.EASY4J_SEATA_NACOS_GROUP, SysConstant.EASY4J_SEATA_NACOS_CLUSTER,
            SysConstant.EASY4J_SEATA_REGISTRY_TYPE, "seata.enabled", "seata.registry",
            "seata.config", "seata.service", "seata.tx-service-group"), DRUID_LOG_SETTINGS.keySet().stream())
            .map(key -> ConfigurationPropertyName.adapt(key, '.'))
            .collect(Collectors.toUnmodifiableSet());

    /**
     * 所有规则均为无状态判断，不创建实例。
     */
    private EnvironmentRefreshPolicy() {
    }

    /**
     * 判断远端字段是否只允许在启动时生效。按 Spring 的宽松命名规则兼容驼峰、下划线和数组下标。
     *
     * @param key 原始属性名，可为空
     * @return 启动属性或其子项返回 true，空键和普通业务属性返回 false
     */
    public static boolean isStartupOnly(String key) {
        if (StrUtil.isBlank(key)) {
            return false;
        }
        /*
         * 按配置段逐级查找，索引项也随父属性受保护。一次判断只遍历当前字段的层级。
         */
        for (var name = ConfigurationPropertyName.adapt(key, '.'); !name.isEmpty(); name = name.getParent()) {
            if (STARTUP_PROPERTIES.contains(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 在绑定和占位符解析之前重建刷新副本中的远端文档。启动属性的增加、修改和删除均不生效。
     *
     * @param target 本轮副本的属性源，不能传入运行环境的属性源
     * @param live 上一次成功的应用环境，仅用于读取
     * @param document 识别当前应用订阅文档的名称判断
     * @throws IllegalArgumentException 传入的副本和运行环境共用同一属性源集合
     */
    public static void retainStartupProperties(MutablePropertySources target, ConfigurableEnvironment live,
            Predicate<String> document) {
        /*
         * 同时枚举旧文档和新文档，覆盖整份删除、多文档 YAML 数量变化及此前不存在的新文档。
         * 按原始源恢复，避免把命令行或本地默认值提升为远端配置。
         */
        var previous = live.getPropertySources();
        if (previous == target) {
            throw new IllegalArgumentException("不能直接修改运行环境的属性源");
        }
        Set<String> names = new LinkedHashSet<>();
        previous.forEach(source -> names.add(source.getName()));
        target.forEach(source -> names.add(source.getName()));
        /*
         * 从低到高处理，给已删除的高优先级 YAML 文档保留原有位置。
         * 若直接追加到末尾，低优先级文档里的同名启动属性会重新生效。
         */
        var ordered = new ArrayList<>(names);
        Collections.reverse(ordered);
        String next = null;
        for (String name : ordered) {
            if (!document.test(name)) {
                continue;
            }
            var incoming = target.get(name);
            Map<String, Object> values = new LinkedHashMap<>();
            if (incoming instanceof MapPropertySource source) {
                values.putAll(source.getSource());
            }
            boolean changed = values.keySet().removeIf(EnvironmentRefreshPolicy::isStartupOnly);
            if (previous.get(name) instanceof MapPropertySource old) {
                for (String key : old.getPropertyNames()) {
                    if (isStartupOnly(key)) {
                        /*
                         * 已经生效的占位符须按原环境解析，不能被同批变动的普通业务键间接改写。
                         */
                        Object value = old.getProperty(key);
                        values.put(key, value instanceof String text ? live.resolvePlaceholders(text) : value);
                        changed = true;
                    }
                }
            }
            if (changed) {
                var retained = new OriginTrackedMapPropertySource(name, values, true);
                if (incoming != null) {
                    target.replace(name, retained);
                } else if (next != null) {
                    target.addBefore(next, retained);
                } else {
                    target.addLast(retained);
                }
            }
            if (target.contains(name)) {
                next = name;
            }
        }
        retainLocalReferences(target, live);
    }

    /**
     * 本地启动属性也可能引用可刷新的远端业务键。保留这些引用的原解析结果，
     * 避免重新派生地址时改变连接池配置，不影响业务键本身和普通本地占位符。
     *
     * @param target 本轮刷新副本的属性源
     * @param live 上一次成功的应用环境
     */
    private static void retainLocalReferences(MutablePropertySources target, ConfigurableEnvironment live) {
        for (var source : target) {
            String name = source.getName();
            if (!name.startsWith("Config resource ") || !(source instanceof MapPropertySource local)
                    || !(live.getPropertySources().get(name) instanceof MapPropertySource old)) {
                continue;
            }
            Map<String, Object> retained = new LinkedHashMap<>();
            for (String key : local.getPropertyNames()) {
                if (local.getProperty(key) instanceof String text && text.contains("${") && isStartupOnly(key)
                        && old.getProperty(key) instanceof String previous) {
                    retained.put(key, live.resolvePlaceholders(previous));
                }
            }
            if (!retained.isEmpty()) {
                var values = new LinkedHashMap<>(local.getSource());
                values.putAll(retained);
                target.replace(name, new OriginTrackedMapPropertySource(name, values, true));
            }
        }
    }

    /**
     * 找到刷新副本对应的运行环境，供需要沿用旧值的处理器读取所属应用的属性源。
     *
     * @param environment 当前启动环境、运行环境或 Spring Cloud 刷新副本
     * @return 刷新副本对应的运行环境，其他环境返回空
     */
    public static Optional<ConfigurableEnvironment> refreshSource(ConfigurableEnvironment environment) {
        /*
         * 同一默认属性源的持有者共享运行环境。原环境本身即使已经登记上下文，
         * 也不属于刷新副本，不能使用进程全局的启动标记判断。
         */
        var owners = EnvironmentResource.refreshOwners(environment);
        return owners.isEmpty() ? Optional.empty() : Optional.of(owners.get(0).getEnvironment());
    }

    /**
     * 判断当前处理器是否正在重建环境，供只在启动时登记的资源和全局状态跳过重复初始化。
     *
     * @param environment 当前处理器接收的环境
     * @return 仅当环境是已登记应用的刷新副本时返回 true
     */
    public static boolean isRefresh(ConfigurableEnvironment environment) {
        return refreshSource(environment).isPresent();
    }

    /**
     * 为启用 Druid 的应用选择本次允许写入的日志开关，实际写入由数据源模块负责。
     *
     * @param environment 当前数据源处理器接收的环境
     * @return 仅首次启动且使用 log4j3 过滤器时返回只读设置，其他情况返回空映射
     */
    public static Map<String, String> druidLogSettings(ConfigurableEnvironment environment) {
        if (isRefresh(environment)) {
            return Map.of();
        }
        String filters = Easy4j.getEnvProperty(SysConstant.DRUID_FILTER, String.class, environment);
        return StrUtil.contains(filters, "log4j3") ? DRUID_LOG_SETTINGS : Map.of();
    }

    /**
     * 决定 Quartz 模块提供的建表默认值，只有启动时允许发起数据库探测。
     *
     * @param environment 本次调度环境
     * @param sourceName 调度模块默认属性源名称
     * @param jdbcStore 当前是否使用 JDBC 存储
     * @param tablesMissing 启动时检查表是否缺失的操作，调用方负责关闭探测连接
     * @return 需要建表时为 always，禁用建表、缺少原默认值或已有表时为 never
     * @throws RuntimeException 启动时数据库探测失败，保留原异常
     */
    public static String quartzSchemaMode(ConfigurableEnvironment environment, String sourceName,
            boolean jdbcStore, BooleanSupplier tablesMissing) {
        if (!jdbcStore || Easy4j.isDbAutoDdlDisabled(environment)) {
            return QUARTZ_SCHEMA_NEVER;
        }
        var source = refreshSource(environment);
        if (source.isEmpty()) {
            return tablesMissing.getAsBoolean() ? QUARTZ_SCHEMA_ALWAYS : QUARTZ_SCHEMA_NEVER;
        }
        /*
         * 只读取模块源，避免将命令行或远端显式覆盖固化为默认值。
         * 运行应用尚无调度默认值时也不在刷新过程中补做数据库探测。
         */
        var defaults = source.get().getPropertySources().get(sourceName);
        return defaults != null && QUARTZ_SCHEMA_ALWAYS.equals(defaults.getProperty(QUARTZ_INITIALIZE_SCHEMA))
                ? QUARTZ_SCHEMA_ALWAYS : QUARTZ_SCHEMA_NEVER;
    }
}
