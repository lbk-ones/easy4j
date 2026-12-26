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
package io.github.lbkones.nacosdubbo3;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertiesPropertySource;

import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 将 Easy4j 的 Nacos 注册中心映射到 Dubbo，并按需加载应用配置。
 * 每个 Spring 环境至多创建一个配置客户端，最后一个容器关闭或启动失败时释放。
 * 只配置服务发现时不读取配置中心。
 */
@Slf4j
@Order(12)
public class EnvironmentInit extends AbstractEasy4jEnvironment {

    public static final String APP_CONFIG_FILE_NAME = "easy4j-module-nacos-dubbo3";
    public static final String CONFIG_NAME = "nacos-config-file";
    public static final String NACOS_HOST = "nacos-properties";
    static final String CLIENT = "easy4j-dubbo-nacos-client";

    /**
     * 保留原有的应用配置属性源标识。
     *
     * @return 应用配置源名称
     */
    @Override
    public String getName() {
        return APP_CONFIG_FILE_NAME;
    }

    /**
     * 远程属性需要按 Data ID 单独管理，统一在环境回调中安装。
     *
     * @return 不向基类额外提供单个静态属性源
     */
    @Override
    public Properties getProperties() {
        return null;
    }

    /**
     * 使用本地配置确定订阅清单，远端应用配置可以补充 Dubbo 注册中心设置。
     * 已由独立配置模块接管的环境和刷新副本不重复订阅。
     *
     * @param environment 本轮启动环境或刷新副本
     * @param application 当前 Spring 应用
     * @throws IllegalStateException 严格模式下无法读取所需配置
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        var sources = environment.getPropertySources();
        if (sources.contains(NACOS_HOST)) {
            sources.remove(NACOS_HOST);
        }
        addCloudAliases(environment);
        /*
         * 刷新沿用运行中的客户端，仅重新计算注册中心和配置中心的地址映射。
         */
        if (!sources.contains(CLIENT) && !sources.contains("easy4j-config-client")
                && !EnvironmentRefreshPolicy.isRefresh(environment)) {
            subscribe(environment);
        }
        /*
         * 原生单注册中心（包括 N/A）及多注册中心均由应用完整管理，
         * 避免将 Easy4j 的 Nacos 凭据附加到另一套注册中心。
         */
        var registries = Binder.get(environment)
                .bind("dubbo.registries", Bindable.mapOf(String.class, Object.class))
                .orElse(Map.of());
        Properties explicit = new Properties();
        for (String prefix : List.of("dubbo.registry", "dubbo.config-center", "dubbo.metadata-report")) {
            expandDubboAddress(environment, prefix, explicit);
        }
        registries.keySet().forEach(id -> expandDubboAddress(environment, "dubbo.registries." + id, explicit));
        if (!explicit.isEmpty()) {
            sources.addFirst(new PropertiesPropertySource("easy4j-dubbo-connections", explicit));
        }
        if (environment.containsProperty("dubbo.registry.address") || !registries.isEmpty()) {
            return;
        }
        NacosPropetiesParse nacos = NacosPropetiesParse.build(environment, false);
        String address = nacos.getNacosDiscoveryUrl();
        if (StrUtil.isBlank(address)) {
            return;
        }
        Properties defaults = new Properties();
        setProperties(defaults, "dubbo.registry.address",
                address.startsWith("nacos://") ? address : "nacos://" + address);
        setProperties(defaults, "dubbo.registry.username", nacos.getNacosDiscoveryUsername());
        setProperties(defaults, "dubbo.registry.password", nacos.getNacosDiscoveryPassword());
        setProperties(defaults, "dubbo.registry.group", nacos.getNacosDiscoveryGroup());
        setProperties(defaults, "dubbo.registry.parameters.namespace", nacos.getNacosDiscoveryNameSpace());
        sources.addLast(new PropertiesPropertySource(NACOS_HOST, defaults));
    }

    /**
     * 在缺少 Easy4j 对应键时兼容原有 Spring Cloud Nacos 分项。
     * 仅从统一模型已声明的对照项读取，不改变其他客户端看到的原始设置。
     *
     * @param environment 提供启动配置的当前环境
     */
    private void addCloudAliases(ConfigurableEnvironment environment) {
        Properties aliases = new Properties();
        for (String key : List.of(
                SysConstant.EASY4J_SCA_NACOS_URL, SysConstant.EASY4J_SCA_NACOS_USERNAME,
                SysConstant.EASY4J_SCA_NACOS_PASSWORD, SysConstant.EASY4J_SCA_FILE_EXTENSION,
                SysConstant.EASY4J_SCA_NACOS_CONFIG_URL, SysConstant.EASY4J_SCA_NACOS_CONFIG_USERNAME,
                SysConstant.EASY4J_SCA_NACOS_CONFIG_PASSWORD, SysConstant.EASY4J_SCA_NACOS_CONFIG_GOURP,
                SysConstant.EASY4J_SCA_NACOS_CONFIG_NAMESPACE, SysConstant.EASY4J_SCA_NACOS_DISCOVERY_URL,
                SysConstant.EASY4J_SCA_NACOS_DISCOVERY_USERNAME, SysConstant.EASY4J_SCA_NACOS_DISCOVERY_PASSWORD,
                SysConstant.EASY4J_SCA_NACOS_DISCOVERY_GROUP, SysConstant.EASY4J_SCA_NACOS_DISCOVERY_NAMESPACE)) {
            String[] names = EjSysProperties.getStaticVs(key);
            if (names != null && names.length > 0 && !environment.containsProperty(key)) {
                setProperties(aliases, key, environment.getProperty(names[0]));
            }
        }
        if (!aliases.isEmpty()) {
            environment.getPropertySources().addLast(new PropertiesPropertySource("easy4j-dubbo-nacos-aliases", aliases));
        }
    }

    /**
     * 仅处理以节点端口结尾再追加凭据的 Nacos 简写，保留其他协议和原生 URL。
     * 用户名或密码缺省时继续使用该 Dubbo 节点自己的分项。
     *
     * @param environment 查询最终生效地址的环境
     * @param prefix 注册中心、配置中心或元数据中心配置前缀
     * @param target 存放拆分后的原生 Dubbo 属性
     */
    private void expandDubboAddress(ConfigurableEnvironment environment, String prefix, Properties target) {
        String address = environment.getProperty(prefix + ".address");
        if (address == null || !address.startsWith("nacos://") || !address.contains(SP.AT)) {
            return;
        }
        ConnectionString connection = ConnectionString.parse(address);
        if (!connection.url().matches("nacos://[^/?#]+:[0-9]+") || connection.port(-1) < 0) {
            return;
        }
        /*
         * 原生 user:数字密码@host:port 的前半段也可能像节点地址。
         * 两边均可解释为节点时，保留 Dubbo 既有的前置认证语义。
         */
        String suffix = address.substring(address.indexOf(SP.AT) + 1);
        if (connection.username() != null && !suffix.contains(SP.AT)
                && ConnectionString.parse(suffix).port(-1) > 0) {
            return;
        }
        target.setProperty(prefix + ".address", connection.url());
        setProperties(target, prefix + ".username", connection.username());
        if (connection.password() != null) {
            target.setProperty(prefix + ".password", connection.password());
        }
    }

    /**
     * 兼容原有 config.url 简写，未指定时使用统一配置中心连接。
     * 地址和认证分开交给 SDK，避免在地址日志中出现凭据。
     *
     * @param configFile 可选的原有数据标识，仅用于兼容单文件调用
     * @return 客户端属性，未指定地址时不含 serverAddr
     */
    public Properties getPropertiesFromEnv(String configFile) {
        var environment = getConfigEnvironment();
        NacosPropetiesParse nacos = NacosPropetiesParse.build(environment, false);
        ConnectionString connection = ConnectionString.parse(environment.getProperty("config.url"));
        if (connection.url() == null) {
            connection = new ConnectionString(nacos.getNacosConfigUrl(),
                    nacos.getNacosConfigUsername(), nacos.getNacosConfigPassword());
        }
        Properties properties = new Properties();
        setProperties(properties, PropertyKeyConst.SERVER_ADDR, StrUtil.removePrefix(connection.url(), "nacos://"));
        setProperties(properties, PropertyKeyConst.USERNAME, connection.username());
        setProperties(properties, PropertyKeyConst.PASSWORD, connection.password());
        setProperties(properties, PropertyKeyConst.NAMESPACE,
                StrUtil.blankToDefault(environment.getProperty("config.namespace"), nacos.getNacosConfigNameSpace()));
        setProperties(properties, "group",
                StrUtil.blankToDefault(environment.getProperty("config.group"), nacos.getNacosConfigGroup()));
        setProperties(properties, "dataId", configFile);
        /*
         * 沿用旧版配置客户端的连接超时、重试次数和重试间隔，时间单位为毫秒。
         */
        properties.setProperty("connectTimeout", "10000");
        properties.setProperty("retryTimes", "3");
        properties.setProperty("retryInterval", "1000");
        return properties;
    }

    /**
     * 按应用、公共配置的旧优先级或统一清单的声明顺序预留属性源。
     * 初始化中途失败时撤销本轮订阅，避免残留部分远端配置或后台线程。
     *
     * @param environment 目标环境，所有订阅共用该环境的配置客户端
     * @throws StartupFailure.InvalidState 严格模式下地址缺失、连接、读取或解析初始配置失败
     */
    private void subscribe(ConfigurableEnvironment environment) {
        var settings = Easy4j.getEjSysPropertiesFromEnv(environment);
        List<String> files = Binder.get(environment)
                .bind(SysConstant.EASY4J_NACOS_DATA_IDS, Bindable.listOf(String.class))
                .orElseGet(() -> ListTs.mutableListOf(environment.getProperty("config.app-config-file"),
                        environment.getProperty("config.config-file")))
                .stream()
                .filter(StrUtil::isNotBlank)
                .map(String::strip)
                .toList();
        if (files.isEmpty()) {
            return;
        }
        Properties properties = getPropertiesFromEnv(null);
        String group = (String) properties.remove("group");
        boolean hasAddress = properties.containsKey(PropertyKeyConst.SERVER_ADDR);
        var listener = new NacosConfigListener(environment, settings.getNacosConfigFileExtension());
        ConfigService client = null;
        try {
            if (!hasAddress) {
                throw new IllegalStateException("请配置 easy4j.nacos-config-url、easy4j.nacos-url 或 config.url");
            }
            client = NacosFactory.createConfigService(properties);
            for (String entry : files) {
                listener.load(client, getDataId(entry), getGroup(entry, group), settings.isNacosConfigStrict());
            }
            listener.initialize();
            ConfigService service = client;
            EnvironmentResource.install(environment, new EnvironmentResource<>(CLIENT, service,
                    current -> {
                        listener.close();
                        close(service);
                    }));
        } catch (NacosException | RuntimeException failure) {
            listener.close();
            if (client != null) {
                close(client);
            }
            if (settings.isNacosConfigStrict()) {
                /*
                 * 只在撤销订阅后报告启动失败。文件清单和 SDK、解析器消息可能含有敏感数据，
                 * 诊断按失败阶段提供检查项，原异常保留在异常链中。
                 */
                if (!hasAddress) {
                    throw new StartupFailure.InvalidState("Dubbo 应用指定了 Nacos 配置文件，但缺少配置中心地址。",
                            "在本地设置 easy4j.nacos-config-url 或公共地址 easy4j.nacos-url。"
                                    + "使用旧版配置时检查 config.url。", failure);
                }
                if (client == null || failure instanceof NacosException) {
                    throw new StartupFailure.InvalidState("Dubbo 应用无法从 Nacos 读取初始配置。",
                            "核对 easy4j.nacos-config-url 或 easy4j.nacos-url，确认应用能连接配置中心，"
                                    + "并检查账号对 easy4j.data-ids 指定文档的读取权限。", failure);
                }
                throw new StartupFailure.InvalidState("Dubbo 应用在严格模式下无法加载 Nacos 初始文档。",
                        "核对 easy4j.data-ids、easy4j.nacos-config-namespace 和 easy4j.nacos-config-group，"
                                + "确认文档已发布且内容非空。检查文档语法是否符合后缀指定的格式，"
                                + "无后缀时检查 easy4j.nacos-config-file-extension。", failure);
            }
            log.warn("无法加载 Nacos 配置 {}，沿用本地配置，异常类型 {}",
                    files, failure.getClass().getSimpleName());
        }
    }

    /**
     * 结束当前配置客户端的全部监听，关闭失败时不遮蔽最初的启动异常。
     *
     * @param service 本次启动创建的配置客户端
     */
    private static void close(ConfigService service) {
        try {
            service.shutDown();
        } catch (NacosException failure) {
            log.warn("Nacos 配置客户端关闭失败，错误码 {}", failure.getErrCode());
        }
    }
}
