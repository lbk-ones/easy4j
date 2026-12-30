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
package io.github.lbkones.base.properties;

import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.function.Function;

/**
 * 解析 Nacos 公共、配置和发现连接。启动时生成订阅清单，运行时按需读取注册连接，
 * 每次构建独立结果，不缓存应用环境和认证信息。
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class NacosPropetiesParse extends StandAbstractEasy4jResolve {

    /**
     * Nacos 公共缺省组。业务模块在没有指定发现组或公共业务组时保留自己的分组。
     */
    static final String DEFAULT_GROUP = "DEFAULT_GROUP";
    static final String DEFAULT_NAMESPACE = "public";

    private String nacosUrl;
    private String nacosUsername;
    private String nacosPassword;
    private String nacosNamespace;
    private String nacosGroup;

    private String nacosConfigUsername;
    private String nacosConfigPassword;
    private String nacosConfigUrl;
    private String nacosConfigNameSpace;
    private String nacosConfigFileExtension;
    private String nacosConfigGroup;

    private String nacosDiscoveryUsername;
    private String nacosDiscoveryPassword;
    private String nacosDiscoveryUrl;
    private String nacosDiscoveryNameSpace;
    private String nacosDiscoveryGroup;

    private List<NacosDataId> dataIds;


    /**
     * 单个配置文档及最终用于订阅的分组，不保留原始查询参数。
     */
    @Data
    public static class NacosDataId {
        private String dataId;
        private String group;
    }

    /**
     * 从本次启动的环境读取 Nacos 连接和配置清单。配置中心与注册中心分别合并，
     * 各自的简写优先于同级分项，最后再继承公共配置。
     *
     * @param env 当前应用环境
     * @param checkConfigUrl 加载远端配置时为 true，仅注册服务时为 false
     * @return 分别供 Nacos 客户端使用的地址、认证信息及数据标识
     * @throws RuntimeException 需要加载配置但缺少配置中心地址或数据标识
     */
    public static NacosPropetiesParse build(Environment env, boolean checkConfigUrl) {
        var settings = Easy4j.getEjSysPropertiesFromEnv(env);
        /*
         * 保持 SCA 原有的公共组优先规则，独立配置客户端使用下方的专用入口。
         */
        String group = StrUtil.firstNonBlank(settings.getNacosGroup(),
                settings.getNacosConfigGroup(), settings.getNacosDiscoveryGroup());
        return parse(settings, ListTs.splitToList(settings.getDataIds(), SP.COMMA), group, checkConfigUrl);
    }

    /**
     * 独立客户端订阅配置时优先使用配置组。公共组默认有值，不能用它覆盖配置专用组。
     * 支持 properties 的逗号列表与 YAML 序列，单个 Data ID 上的分组仍然优先。
     *
     * @param environment 所属应用环境，传入 null 时沿用当前环境
     * @return 已校验地址和订阅清单的配置中心连接
     * @throws IllegalStateException 未配置地址或有效 Data ID
     */
    public static NacosPropetiesParse forConfigClient(Environment environment) {
        var env = environment == null ? Easy4j.currentEnvironment() : environment;
        var settings = Easy4j.getEjSysPropertiesFromEnv(env);
        var entries = env == null ? List.<String>of() : Binder.get(env)
                .bind(SysConstant.EASY4J_NACOS_DATA_IDS, Bindable.listOf(String.class))
                .orElse(List.of());
        String group = StrUtil.firstNonBlank(settings.getNacosConfigGroup(), settings.getNacosGroup());
        return parse(settings, entries.stream().filter(StrUtil::isNotBlank).map(String::strip).toList(), group, true);
    }

    /**
     * 为 RPC 和任务调度生成独立的 Naming 客户端配置，读取启动连接无需订阅配置文档。
     * 模块分项优先于服务发现及公共连接，仅配置了配置中心时复用它的连接。
     * 当模块指定不同的服务器时不向该地址发送启动账号和密码，避免向独立集群泄露凭据。
     *
     * @param settings 当前应用启动时绑定的全局配置，非空
     * @param overrides 模块自身的注册连接、分组和超时配置，非空
     * @return 本次创建客户端使用的快照，修改快照不会影响启动配置及其他模块
     * @throws IllegalArgumentException 连接简写只包含认证信息而缺少地址
     */
    public static RpcProperties.Nacos forRegistry(EjSysProperties settings, RpcProperties.Nacos overrides) {
        return mergeRegistry(connections(settings), overrides);
    }

    /**
     * 运行时只读取注册连接涉及的分项，保留公共连接、配置中心和发现服务之间的继承关系。
     *
     * @param environment 所属应用环境，为空时使用当前环境
     * @param overrides 模块的注册连接及超时配置，非空
     * @return 本次解析的注册配置，不持有属性源
     * @throws IllegalArgumentException 连接简写只有认证信息而缺少地址
     */
    public static RpcProperties.Nacos forRegistryFromEnv(Environment environment, RpcProperties.Nacos overrides) {
        var env = environment == null ? Easy4j.currentEnvironment() : environment;
        if (env != null && env.getProperty(SysConstant.PARAM_PREFIX, Object.class) instanceof EjSysProperties root) {
            return forRegistry(root, overrides);
        }
        /*
         * 三组连接是根配置下的扁平键。共用本次读取的 Binder，避免绑定订阅清单和其他模块。
         */
        var binder = env == null ? new Binder() : Binder.get(env);
        var string = Bindable.of(String.class);
        Function<String, String> value = key -> binder.bind(key, string).orElse(null);
        var common = new Endpoint(value.apply(SysConstant.EASY4J_SCA_NACOS_URL),
                value.apply(SysConstant.EASY4J_SCA_NACOS_USERNAME),
                value.apply(SysConstant.EASY4J_SCA_NACOS_PASSWORD),
                binder.bind(SysConstant.EASY4J_NACOS_NAMESPACE, string).orElse(DEFAULT_NAMESPACE),
                binder.bind(SysConstant.EASY4J_NACOS_GROUP, string).orElse(DEFAULT_GROUP));
        var config = new Endpoint(value.apply(SysConstant.EASY4J_SCA_NACOS_CONFIG_URL),
                value.apply(SysConstant.EASY4J_SCA_NACOS_CONFIG_USERNAME),
                value.apply(SysConstant.EASY4J_SCA_NACOS_CONFIG_PASSWORD),
                value.apply(SysConstant.EASY4J_SCA_NACOS_CONFIG_NAMESPACE),
                value.apply(SysConstant.EASY4J_SCA_NACOS_CONFIG_GOURP));
        var discovery = new Endpoint(value.apply(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_URL),
                value.apply(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_USERNAME),
                value.apply(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_PASSWORD),
                value.apply(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_NAMESPACE),
                value.apply(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_GROUP));
        return mergeRegistry(new Connections(common, config, discovery), overrides);
    }

    /**
     * 合并注册覆盖项。只有显式的专用组或非缺省公共组才能覆盖模块自己的默认组。
     *
     * @param settings 尚未继承公共值的三组连接
     * @param overrides 模块提供的注册配置
     * @return 独立的注册客户端参数
     * @throws IllegalArgumentException 连接简写只有认证信息而缺少地址
     */
    private static RpcProperties.Nacos mergeRegistry(Connections settings, RpcProperties.Nacos overrides) {
        var startup = resolveConnections(settings);
        boolean configOnly = StrUtil.isBlank(startup.getNacosDiscoveryUrl())
                && StrUtil.isNotBlank(startup.getNacosConfigUrl());
        String address = configOnly ? startup.getNacosConfigUrl() : startup.getNacosDiscoveryUrl();
        String namespace = configOnly ? startup.getNacosConfigNameSpace() : startup.getNacosDiscoveryNameSpace();
        String group = configOnly ? settings.config.group : settings.discovery.group;
        if (StrUtil.isBlank(group) && !DEFAULT_GROUP.equals(settings.common.group)) {
            group = settings.common.group;
        }

        /*
         * 保留模块地址中的原始简写，使后续程序化切换地址时不会沿用老地址的内联密码。
         * 上层凭据仅用来填充缺少的分项，显式空密码也有意义。
         */
        var module = ConnectionString.parse(overrides.getServerAddr());
        var result = new RpcProperties.Nacos(overrides.getGroup());
        result.setServerAddr(StrUtil.blankToDefault(overrides.getServerAddr(), address));
        result.setNamespace(StrUtil.blankToDefault(overrides.getNamespace(), namespace));
        result.setGroup(overrides.resolveGroup(group));
        result.setCheckPeriod(overrides.getCheckPeriod());
        result.setConnectTimeout(overrides.getConnectTimeout());
        result.setUsername(overrides.getUsername());
        result.setPassword(overrides.getPassword());
        if (module.url() == null || module.url().equals(address)) {
            if (result.getUsername() == null) {
                result.setUsername(configOnly ? startup.getNacosConfigUsername() : startup.getNacosDiscoveryUsername());
            }
            if (result.getPassword() == null) {
                result.setPassword(configOnly ? startup.getNacosConfigPassword() : startup.getNacosDiscoveryPassword());
            }
        }
        return result;
    }

    /**
     * 本次解析使用的单组原始分项，仅在合并期间持有，不输出凭据。
     *
     * @param url 连接简写
     * @param username 分项用户名
     * @param password 分项密码
     * @param namespace 命名空间
     * @param group 显式分组
     */
    private record Endpoint(String url, String username, String password, String namespace, String group) {
    }

    /**
     * 同一次解析的原始连接，保留尚未继承的分组供模块选择默认值。
     *
     * @param common 公共连接
     * @param config 配置中心连接
     * @param discovery 发现服务连接
     */
    private record Connections(Endpoint common, Endpoint config, Endpoint discovery) {
    }

    /**
     * 复用启动时已经绑定的连接，避免再次读取环境。
     *
     * @param settings 启动配置或直接提供的配置对象
     * @return 保留显式分组的原始连接
     */
    private static Connections connections(EjSysProperties settings) {
        return new Connections(
                new Endpoint(settings.getNacosUrl(), settings.getNacosUsername(), settings.getNacosPassword(),
                        settings.getNacosNameSpace(), settings.getNacosGroup()),
                new Endpoint(settings.getNacosConfigUrl(), settings.getNacosConfigUsername(),
                        settings.getNacosConfigPassword(), settings.getNacosConfigNamespace(), settings.getNacosConfigGroup()),
                new Endpoint(settings.getNacosDiscoveryUrl(), settings.getNacosDiscoveryUsername(),
                        settings.getNacosDiscoveryPassword(), settings.getNacosDiscoveryNamespace(),
                        settings.getNacosDiscoveryGroup()));
    }

    /**
     * 启动和运行时按相同顺序合并简写、专用分项和公共分项。
     *
     * @param settings 尚未合并的连接分项
     * @return 合并后的连接，尚未解析订阅清单
     * @throws IllegalArgumentException 任一连接简写只有认证信息而缺少地址
     */
    private static NacosPropetiesParse resolveConnections(Connections settings) {
        ConnectionString common = parseConnection(SysConstant.EASY4J_SCA_NACOS_URL, settings.common.url)
                .withDefaults(settings.common.username, settings.common.password);
        ConnectionString config = parseConnection(SysConstant.EASY4J_SCA_NACOS_CONFIG_URL,
                settings.config.url)
                .withDefaults(
                        StrUtil.blankToDefault(settings.config.username, common.username()),
                        StrUtil.blankToDefault(settings.config.password, common.password()));
        ConnectionString discovery = parseConnection(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_URL,
                settings.discovery.url)
                .withDefaults(
                        StrUtil.blankToDefault(settings.discovery.username, common.username()),
                        StrUtil.blankToDefault(settings.discovery.password, common.password()));

        String commonGroup = settings.common.group;
        String nacosNameSpace = settings.common.namespace;
        String configGroup = settings.config.group;
        String discoveryGroup = settings.discovery.group;
        NacosPropetiesParse result = new NacosPropetiesParse();
        result.setNacosUrl(common.url());
        result.setNacosUsername(common.username());
        result.setNacosPassword(common.password());
        result.setNacosNamespace(nacosNameSpace);
        result.setNacosGroup(commonGroup);

        result.setNacosConfigUsername(config.username());
        result.setNacosConfigPassword(config.password());
        result.setNacosConfigUrl(StrUtil.blankToDefault(config.url(), common.url()));
        result.setNacosConfigNameSpace(
                StrUtil.blankToDefault(settings.config.namespace, nacosNameSpace));
        result.setNacosConfigGroup(StrUtil.blankToDefault(configGroup, commonGroup));

        result.setNacosDiscoveryUsername(discovery.username());
        result.setNacosDiscoveryPassword(discovery.password());
        result.setNacosDiscoveryUrl(StrUtil.blankToDefault(discovery.url(), common.url()));
        result.setNacosDiscoveryNameSpace(
                StrUtil.blankToDefault(settings.discovery.namespace, nacosNameSpace));
        result.setNacosDiscoveryGroup(StrUtil.blankToDefault(discoveryGroup, commonGroup));
        return result;
    }

    /**
     * 使用已合并的连接，按声明顺序解析带分组的订阅项。
     *
     * @param ejSysProperties 当前环境已绑定的统一配置
     * @param dataIds 各客户端读取的文档清单
     * @param defaultGroup 未指定查询参数时使用的分组
     * @param checkConfigUrl 仅配置中心必需校验地址和文档清单
     * @return 新的 Nacos 运行参数
     * @throws IllegalStateException 必需的配置中心参数不完整
     * @throws IllegalArgumentException 任一连接简写只有认证信息而缺少地址
     */
    private static NacosPropetiesParse parse(EjSysProperties ejSysProperties, List<String> dataIds,
                                             String defaultGroup, boolean checkConfigUrl) {
        NacosPropetiesParse result = resolveConnections(connections(ejSysProperties));
        result.setNacosConfigFileExtension(ejSysProperties.getNacosConfigFileExtension());
        List<NacosDataId> dataIdsList = ListTs.mutableListOf();
        for (String entry : dataIds) {
            String dataId = result.getDataId(entry);
            String group = result.getGroup(entry, defaultGroup);
            NacosDataId nacosDataId = new NacosDataId();
            nacosDataId.setDataId(dataId);
            nacosDataId.setGroup(group);
            dataIdsList.add(nacosDataId);
        }
        result.setDataIds(dataIdsList);
        /*
         * 仅订阅配置的客户端要求这两项。按合并后的地址和实际文档清单分别提示，避免建议覆盖有效配置。
         */
        if (checkConfigUrl && (StrUtil.isBlank(result.getNacosConfigUrl()) || dataIdsList.isEmpty())) {
            String address = StrUtil.isBlank(result.getNacosConfigUrl())
                    ? "请设置 " + SysConstant.EASY4J_SCA_NACOS_CONFIG_URL + " 或公共地址 "
                    + SysConstant.EASY4J_SCA_NACOS_URL + "。" : "";
            String documents = dataIdsList.isEmpty()
                    ? "请设置 " + SysConstant.EASY4J_NACOS_DATA_IDS + "，多个 Data ID 用逗号分隔。" : "";
            throw new StartupFailure.InvalidState("Nacos 配置中心缺少订阅所需的参数。", address + documents);
        }
        return result;
    }

}
