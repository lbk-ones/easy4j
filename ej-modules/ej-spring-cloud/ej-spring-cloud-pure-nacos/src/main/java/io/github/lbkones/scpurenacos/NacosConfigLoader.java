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
package io.github.lbkones.scpurenacos;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.AbstractListener;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import io.github.lbkones.scpurenacos.NacosStandProperties.DataId;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 为各版本 Spring Boot 的启动入口加载和监听独立 Nacos 配置，不依赖版本专属的启动接口。
 * 沿用单应用模型，首次成功加载后复用选中的连接，推送线程更新订阅时的环境。
 * 创建、重载和释放由类锁串行保护，启动失败或拥有连接的应用关闭时取消订阅并释放客户端。
 */
class NacosConfigLoader {

    private static final int READ_TIMEOUT_MS = 5000;
    private static ConfigService configService;
    private static LegacyDefaultNamespaceClient legacyClient;
    private static ConfigurableEnvironment owner;
    private static final Set<String> subscriptions = new HashSet<>();

    /**
     * 根据已经拆分的连接参数创建客户端配置，保留自定义命名空间 ID 和独立凭据。
     * 默认空间交由宿主选用的客户端按自身协议处理，应用侧仍然显示为 public。
     *
     * @param parse 本次启动解析出的 Nacos 参数
     * @return 新建的客户端属性，连接和读取超时单位为毫秒
     */
    static Properties buildNacosProperties(NacosStandProperties parse) {
        Properties properties = new Properties();
        properties.put("serverAddr", parse.getNacosConfigServerAddr());
        String namespace = parse.getNacosConfigNamespace();
        if (StringUtils.hasText(namespace)) {
            /*
             * 旧版服务端按空租户保存默认配置。传入空值时，2.x 客户端使用空租户，
             * 3.x 客户端解析为 public。查询和订阅必须使用同一命名空间，不能跨空间重试。
             */
            properties.setProperty("namespace", NacosConfigConstants.DEFAULT_NAMESPACE.equals(namespace) ? "" : namespace);
        }
        if (StringUtils.hasText(parse.getNacosConfigUsername())) {
            properties.put("username", parse.getNacosConfigUsername());
        }
        if (StringUtils.hasText(parse.getNacosConfigPassword())) {
            properties.put("password", parse.getNacosConfigPassword());
        }
        properties.put("connectTimeout", 3000);
        properties.put("readTimeout", READ_TIMEOUT_MS);
        return properties;
    }

    /**
     * 检查启动所需的连接和分组信息是否齐全。
     *
     * @param text 待检查的参数，各项可为空
     * @return 任意一项为空或仅含空白时返回 true
     */
    public boolean hasBlankStr(String... text) {
        for (String s : text) {
            if (!StringUtils.hasText(s)) {
                return true;
            }
        }
        return false;
    }


    /**
     * 区分 Spring Cloud 的临时父环境与主应用。仅主应用在本地属性源就绪后创建订阅。
     * 未使用 bootstrap 的应用保留环境准备阶段的加载时机。
     *
     * @param environment 当前应用的可配置环境
     * @param application 当前启动或刷新使用的 Spring 应用
     * @throws RuntimeException 首次连接、获取或解析配置失败
     */
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        MutablePropertySources sources = environment.getPropertySources();
        /*
         * BootstrapApplicationListener 仅在临时父环境保留 bootstrap 属性源，文件名可自定义。
         * LegacyContextRefresher 重建环境时可能只通知父环境，仍需沿用已有连接重新读取。
         */
        if (!sources.contains("refreshArgs")) {
            if (sources.contains("bootstrap")) {
                return;
            }
            if (sources.contains("springCloudDefaultProperties")) {
                if (application.getInitializers().stream().noneMatch(AfterBootstrap.class::isInstance)) {
                    application.addInitializers(new AfterBootstrap(application));
                }
                return;
            }
        }
        load(environment, application);
    }

    /**
     * Spring Cloud 在最高优先级加 5 时挂载父上下文。经过加密组件包装的属性源
     * 可能到此时才合并到主环境，紧随其后读取可保留原有优先级和本地开关。
     */
    @Order(Ordered.HIGHEST_PRECEDENCE + 6)
    private final class AfterBootstrap implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        private final SpringApplication application;

        /**
         * 保留主应用，用于解析启用注解和 Data ID。
         *
         * @param application 当前启动的主应用
         */
        private AfterBootstrap(SpringApplication application) {
            this.application = application;
        }

        /**
         * 使用挂载父上下文后的主环境接收首次配置及后续推送。
         *
         * @param context 启动中的主应用上下文
         * @throws RuntimeException 首次加载 Nacos 配置失败
         */
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            load(context.getEnvironment(), application);
        }
    }

    /**
     * 追加远程属性源，并按每个 Data ID 的刷新开关登记监听。
     * 首次启动时记录生效的补读时长。未启用或连接参数不全时跳过。
     *
     * @param environment 接收远程配置的环境
     * @param application 当前启动或刷新使用的 Spring 应用
     * @throws RuntimeException 首次连接、获取或解析配置失败
     */
    private void load(ConfigurableEnvironment environment, SpringApplication application) {
        NacosStandProperties parse = NacosStandProperties.parse(environment, application);
        if (parse == null || !parse.isConfigEnabled()) {
            return;
        }

        String addr = parse.getNacosConfigServerAddr();
        String userName = parse.getNacosConfigUsername();
        String nacosPassword = parse.getNacosConfigPassword();
        String configNamespace = parse.getNacosConfigNamespace();
        String nacosConfigGroup = parse.getNacosConfigGroup();
        List<DataId> dataIds = parse.getDataIds();
        if (dataIds == null || dataIds.isEmpty()) {
            log(true, "No Nacos Data IDs configured");
            return;
        }
        if (hasBlankStr(addr, userName, nacosPassword, configNamespace, nacosConfigGroup)) {
            log(true, "Incomplete Nacos connection settings, skipping configuration");
            return;
        }
        try (InputStream stream = new ClassPathResource("nacos-version.txt").getInputStream()) {
            log(false, "current nacos client " + StreamUtils.copyToString(stream, StandardCharsets.UTF_8).trim());
        } catch (IOException ignored) {
            /*
             * 版本资源仅供诊断，兼容路径由实际读取结果决定。
             */
        }
        /*
         * 环境重建和关闭共用同一把锁。推送线程只更新属性源，不在此锁内等待应用刷新。
         */
        synchronized (NacosConfigLoader.class) {
            try {
                /*
                 * 仅首次启动打印本地生效值，避免旧版空间适配和环境重建重复输出。
                 * 不打印完整连接参数或远程配置内容。
                 */
                if (owner == null) {
                    Duration timeout = parse.getStartupRetryTimeout();
                    String policy = timeout.isZero()
                            ? "已关闭补读，仍执行首次查询并按刷新开关监听。"
                            : "首次未找到的配置共用此补读时长。设为 0 可跳过补读，不影响首次查询和监听。";
                    log(false, "Nacos 启动补读参数 " + NacosConfigConstants.NACOS_CONFIG_STARTUP_RETRY_TIMEOUT
                            + "=" + timeout.toMillis() + "ms（默认 "
                            + NacosStandProperties.DEFAULT_STARTUP_RETRY_TIMEOUT.getSeconds() + "s）。" + policy);
                }
                Properties properties = buildNacosProperties(parse);
                if (configService == null && legacyClient == null) {
                    configService = NacosFactory.createConfigService(properties);
                }
                /*
                 * 整批配置均未命中时才尝试旧协议。任一配置已命中、已选择过租户、显式自定义
                 * 空间或连接异常时都不切换，保证同一应用不会混用两套配置和订阅。
                 */
                boolean allowLegacy = owner == null && configService != null
                        && NacosConfigConstants.DEFAULT_NAMESPACE.equals(configNamespace)
                        && LegacyDefaultNamespaceClient.usesPublicNamespace(properties);
                boolean found = loadSources(environment, parse, allowLegacy);
                if (!found && allowLegacy && "UP".equals(configService.getServerStatus())) {
                    log(false, "No configuration in public, retrying the legacy Nacos default namespace"
                            + "（旧版默认空间适配，不受启动补读开关影响）");
                    closeClients();
                    legacyClient = new LegacyDefaultNamespaceClient(properties);
                    found = loadSources(environment, parse, false);
                }
                if (!found) {
                    throw new IllegalStateException("No Nacos configuration found for " + parse.getApplicationName());
                }
                if (owner == null) {
                    owner = environment;
                }
            } catch (Exception ex) {
                /*
                 * 首次启动尚无容器负责释放资源。将异常交还给 Spring，避免配置错误终止整个 JVM。
                 * 环境重建失败时保留既有订阅，不重新选择命名空间。
                 */
                if (owner == null) {
                    try {
                        closeClients();
                    } catch (Exception cleanup) {
                        ex.addSuppressed(cleanup);
                    }
                    throw new IllegalStateException("Failed to load Nacos configuration", ex);
                }
                log(true, "Failed to reload Nacos configuration: " + ex.getMessage());
            }
        }
    }

    /**
     * 按声明顺序加载当前空间中的配置。首次启动时为未找到的配置留出原位置，
     * 选定连接后才为这些配置注册监听和补读，保持本地、主配置及共享配置的优先级。
     *
     * @param environment 本次加载的应用环境
     * @param settings 已解析的主配置、共享配置及刷新开关
     * @param allowLegacy 全部未找到时是否先交由调用方尝试旧版默认空间
     * @return 有配置加载成功时返回 true，所有配置都不存在时返回 false
     * @throws NacosException 查询或订阅失败
     * @throws IllegalStateException 找到的配置全部为空、无法解析或等待补读时被中断
     */
    private boolean loadSources(ConfigurableEnvironment environment, NacosStandProperties settings,
                                boolean allowLegacy) throws NacosException {
        boolean loaded = false;
        boolean foundEmptyValue = false;
        MutablePropertySources sources = environment.getPropertySources();
        Map<DataId, PropertySource<?>> missing = new LinkedHashMap<>();
        for (DataId item : settings.getDataIds()) {
            String sourceName = item.getGroup() + "@" + item.getDataId();
            String config = readConfig(item, READ_TIMEOUT_MS);
            if (!StringUtils.hasText(config)) {
                /*
                 * 只补读首次启动时返回 null 的配置。空文本是明确的服务端结果，
                 * 环境重建时也不能用占位源覆盖已有的远程值。
                 */
                if (config != null) {
                    foundEmptyValue = true;
                } else if (owner == null) {
                    PropertySource<?> placeholder = SCPropertySourceUtils.autoParse(sourceName, null);
                    sources.addLast(placeholder);
                    missing.put(item, placeholder);
                }
                log(false, "Missing or empty Nacos configuration " + sourceName);
                continue;
            }
            PropertySource<?> source = SCPropertySourceUtils.autoParse(sourceName, config);
            if (source == null) {
                throw new IllegalStateException("Cannot parse Nacos configuration: " + sourceName);
            }
            sources.addLast(source);
            subscribe(environment, settings, item, sourceName);
            loaded = true;
        }
        if (!loaded && !foundEmptyValue && allowLegacy) {
            /*
             * 旧版默认空间的正常启动无需等待补读，移除本轮占位后再按原顺序加载。
             */
            missing.values().forEach(source -> sources.remove(source.getName()));
            return false;
        }
        if (!missing.isEmpty()) {
            loaded |= recoverMissing(environment, settings, missing);
        }
        if (!loaded && foundEmptyValue) {
            throw new IllegalStateException("All Nacos configurations are empty");
        }
        return loaded;
    }

    /**
     * 按启动时选择的连接读取配置，首次查询和补读不能混用不同命名空间。
     *
     * @param item 配置名称和所属分组
     * @param timeoutMs 本次请求剩余的读取时间，单位为毫秒，必须为正
     * @return 客户端返回的文本，未取得内容时为 null
     * @throws NacosException 客户端查询失败
     */
    private String readConfig(DataId item, long timeoutMs) throws NacosException {
        return legacyClient == null
                ? configService.getConfig(item.getDataId(), item.getGroup(), timeoutMs)
                : legacyClient.getConfig(item.getDataId(), item.getGroup(), timeoutMs);
    }

    /**
     * 处理服务端已保存配置但尚未完成缓存更新时的短暂未命中。
     * 各项共用一个启动补读窗口，记录监听状态、补读决策和结果，不逐次记录轮询请求。
     * 时长为零或超时后保留已加载配置，开启刷新时仍可接收后续推送。
     *
     * @param environment 本次启动的环境
     * @param settings 提供全局刷新开关和启动补读时长的本地配置
     * @param missing 按声明顺序保存的未命中项及其占位源，处理成功后从表中移除
     * @return 补读或回调取得有效配置时返回 true
     * @throws NacosException 查询或注册监听失败
     * @throws IllegalStateException 等待补读时被中断
     */
    private boolean recoverMissing(ConfigurableEnvironment environment, NacosStandProperties settings,
                                   Map<DataId, PropertySource<?>> missing) throws NacosException {
        MutablePropertySources sources = environment.getPropertySources();
        /*
         * 先按开关订阅，再确认当前内容，覆盖第一次查询与注册间的发布。
         */
        Duration timeout = settings.getStartupRetryTimeout();
        String action = timeout.isZero() ? "跳过补读" : "开始补读";
        for (Map.Entry<DataId, PropertySource<?>> entry : missing.entrySet()) {
            String name = entry.getValue().getName();
            subscribe(environment, settings, entry.getKey(), name);
            String listener = subscriptions.contains(name) ? "监听已注册" : "监听未开启";
            log(false, "Nacos " + action + " " + name + "，" + listener);
        }
        /*
         * 仅使用共享配置的应用可以关闭补读。保留占位和监听，后续发布主配置时仍按原优先级生效。
         */
        if (timeout.isZero()) {
            return false;
        }
        boolean loaded = false;
        long start = System.nanoTime();
        long deadline = start + timeout.toNanos();
        long delayMs = 100;
        while (!missing.isEmpty()) {
            Iterator<Map.Entry<DataId, PropertySource<?>>> iterator = missing.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<DataId, PropertySource<?>> entry = iterator.next();
                PropertySource<?> placeholder = entry.getValue();
                String name = placeholder.getName();
                long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                String content = null;
                if (remainingMs > 0 && sources.get(name) == placeholder) {
                    content = readConfig(entry.getKey(), Math.min(READ_TIMEOUT_MS, remainingMs));
                }
                /*
                 * 回调若已替换占位源，较早发出的查询结果不可再覆盖它。
                 * 在同一把锁内检查和替换，避免丢失同时到达的推送。
                 */
                boolean recovered;
                boolean timedOut = false;
                synchronized (sources) {
                    PropertySource<?> current = sources.get(name);
                    if (current != placeholder) {
                        recovered = !SCPropertySourceUtils.toMap(current).isEmpty();
                    } else if (content != null) {
                        updatePropertySource(environment, name, content);
                        recovered = StringUtils.hasText(content);
                    } else if (remainingMs > 0) {
                        continue;
                    } else {
                        recovered = false;
                        timedOut = true;
                    }
                }
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                String status = recovered ? "补读成功" : "补读结束，配置为空";
                if (timedOut) {
                    status = "补读超时";
                }
                log(!recovered, "Nacos " + status + " " + name + "，耗时 " + elapsedMs + "ms");
                loaded |= recovered;
                iterator.remove();
            }
            if (missing.isEmpty()) {
                break;
            }
            /*
             * 多个应用同时启动时错开请求，逐步拉长间隔。网络请求和等待都计入同一窗口，
             * 不持有属性源锁等待，允许客户端回调先更新环境。
             */
            long pauseMs = ThreadLocalRandom.current().nextLong(delayMs / 2, delayMs + 1);
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(TimeUnit.MILLISECONDS.toNanos(pauseMs),
                        deadline - System.nanoTime()));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while loading Nacos configurations", ex);
            }
            delayMs = Math.min(800, delayMs * 2);
        }
        return loaded;
    }

    /**
     * 为当前配置登记一次监听。单项开关优先于全局开关，只有登记成功才记录订阅。
     *
     * @param environment 将接收属性变更的应用环境
     * @param settings 当前应用的刷新配置
     * @param item 配置名称、分组和单项刷新设置
     * @param sourceName 对应的属性源名称
     * @throws NacosException SDK 注册监听失败
     */
    private void subscribe(ConfigurableEnvironment environment, NacosStandProperties settings,
                           DataId item, String sourceName) throws NacosException {
        String refreshEnabled = NacosStandProperties.blankToDefault(
                item.getQueryMap().get(NacosConfigConstants.REFRESH_ENABLED),
                String.valueOf(settings.isCloudRefreshEnabled()));
        if (!"true".equals(refreshEnabled) || subscriptions.contains(sourceName)) {
            return;
        }
        Listener listener = new AbstractListener() {
            /**
             * 在 SDK 管理的回调线程内更新属性源，再通知可用的刷新作用域。
             *
             * @param configInfo 最新配置内容，删除时可为空
             */
            @Override
            public void receiveConfigInfo(String configInfo) {
                log(false, "received Nacos configuration for " + sourceName);
                Set<String> keys = updatePropertySource(environment, sourceName, configInfo);
                CloudPropertiesRefresh refresh = CloudPropertiesRefreshHolder.cloudPropertiesRefresh;
                if (refresh != null) {
                    refresh.sendRefreshEvent(keys);
                }
            }
        };
        if (legacyClient == null) {
            configService.addListener(item.getDataId(), item.getGroup(), listener);
        } else {
            legacyClient.addListener(item.getDataId(), item.getGroup(), listener);
        }
        subscriptions.add(sourceName);
    }

    /**
     * 只响应原启动环境的关闭事件，避免子容器或临时刷新上下文释放主应用的订阅。
     *
     * @param environment 正在关闭的应用环境
     * @throws NacosException 客户端关闭失败
     */
    static synchronized void close(Environment environment) throws NacosException {
        if (owner == environment) {
            closeClients();
        }
    }

    /**
     * 在加载器锁内释放当前选中的客户端。即使关闭异常也清除登记，允许下一次启动。
     *
     * @throws NacosException SDK 关闭失败
     */
    private static void closeClients() throws NacosException {
        try {
            if (legacyClient != null) {
                legacyClient.close();
            } else if (configService != null) {
                configService.shutDown();
            }
        } finally {
            legacyClient = null;
            configService = null;
            owner = null;
            subscriptions.clear();
        }
    }

    /**
     * 仅比较同一 Data ID 的前后值，在原位置替换属性源以维持优先级。
     *
     * @param environment 接收推送的应用环境
     * @param resourceName 分组与 Data ID 组成的属性源名称
     * @param content 最新内容，空值表示删除该源的配置项
     * @return 新增、修改及删除的键，无变化时返回空集合
     * @throws IllegalArgumentException 无法识别配置格式
     */
    static Set<String> updatePropertySource(ConfigurableEnvironment environment, String resourceName, String content) {
        PropertySource<?> updated = SCPropertySourceUtils.autoParse(resourceName, content);
        if (updated == null) {
            throw new IllegalArgumentException("Cannot parse Nacos configuration: " + resourceName);
        }
        MutablePropertySources sources = environment.getPropertySources();
        synchronized (sources) {
            Map<String, Object> previous = SCPropertySourceUtils.toMap(sources.get(resourceName));
            Map<String, Object> current = SCPropertySourceUtils.toMap(updated);
            Set<String> keys = new HashSet<>(previous.keySet());
            keys.addAll(current.keySet());
            keys.removeIf(key -> Objects.equals(previous.get(key), current.get(key)));
            if (sources.contains(resourceName)) {
                sources.replace(resourceName, updated);
            } else {
                sources.addLast(updated);
            }
            return keys;
        }
    }

    /**
     * 在日志系统初始化之前输出客户端启动或刷新信息。
     *
     * @param error 是否使用标准错误流
     * @param msg 待输出的消息
     */
    public void log(boolean error, String msg) {
        if (error) {
            System.err.println(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")) + " [ERROR] " + msg);
        } else {
            System.out.println(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")) + " [INFO] " + msg);
        }
    }

}
