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
package io.github.lbkones.knife4jnacosagg;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.common.utils.config.StringConfigToPropertySourceUtils;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.base.properties.EjSysFieldInfo;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.Knife4jRouter;
import io.github.lbkones.configapi.ConfigCenterFactory;
import io.github.lbkones.base.resolve.BootStrapSpecialVsResolve;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.pure.collection.ListTs;
import lombok.Data;
import org.jspecify.annotations.Nullable;
import org.jspecify.annotations.NonNull;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.OriginTrackedMapPropertySource;
import org.springframework.core.env.*;

import java.util.*;

/**
 * 在应用启动阶段加载 Nacos 文档路由。配置客户端只在本次加载期间有效，
 * 服务发现连接由聚合 Servlet 在应用运行期间单独管理，环境刷新不重建目录。
 *
 * @author bokun.li
 * @date 2025/10/22
 */
public class DocNacosAggEnvironment extends AbstractEasy4jEnvironment {

    /**
     * 返回模块注册属性源时沿用的名称。
     *
     * @return 文档聚合模块的固定标识
     */
    @Override
    public String getName() {
        return "easy4j-module-knife4j-nacos-aggregation";
    }

    /**
     * 路由依赖远端数据，延后至环境回调一次性发布。
     *
     * @return 不额外加载本地文件
     */
    @Override
    public Properties getProperties() {
        return null;
    }

    /**
     * 将聚合属性加入当前应用。显式关闭或处理刷新副本时不连接配置中心。
     *
     * @param environment 当前启动环境或 Spring Cloud 刷新副本
     * @param application 当前应用，不保留其引用
     * @throws IllegalStateException 读取配置失败或缺少指定文档
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        /*
         * 文档编号在聚合 Servlet 初始化时固定。保留运行环境的目录和订阅中心，
         * 避免在刷新副本中重读文档、创建新的订阅中心并替换现有订阅。
         */
        if (EnvironmentRefreshPolicy.isRefresh(environment)) {
            return;
        }
        if (!environment.getProperty("easy4j.knife4j-nacos-aggregation", Boolean.class, true)
                || !environment.getProperty("knife4j.enable-aggregation", Boolean.class, true)
                || !environment.getProperty("knife4j.nacos.enable", Boolean.class, true)) {
            return;
        }
        overrideEnv(environment, prepare());
    }

    /**
     * 为配置中心和注册中心分别绑定连接，匿名集群不发送空凭据。
     *
     * @param address Nacos 地址或逗号分隔的地址列表
     * @param namespace 命名空间标识，可以为空
     * @param username 用户名，匿名时为空
     * @param password 密码，匿名时为空
     * @return 仅用于创建本次客户端的配置
     */
    static Properties connection(String address, String namespace, String username, String password) {
        Properties properties = new Properties();
        String server = StrUtil.removeSuffix(StrUtil.removePrefix(StrUtil.removePrefix(
                address, "http://"), "nacos://"), "/");
        properties.setProperty(PropertyKeyConst.SERVER_ADDR, StrUtil.removeSuffix(server, "/nacos"));
        if (StrUtil.isNotBlank(namespace)) {
            properties.setProperty(PropertyKeyConst.NAMESPACE, namespace);
        }
        if (StrUtil.isNotBlank(username)) {
            properties.setProperty(PropertyKeyConst.USERNAME, username);
        }
        if (StrUtil.isNotBlank(password)) {
            properties.setProperty(PropertyKeyConst.PASSWORD, password);
        }
        return properties;
    }

    /**
     * 使用原生客户端读取每份文档，逐个保留路由，避免多个 YAML 列表的首项相互覆盖。
     *
     * @return Easy4j 属性、原生路由及当前 UI 使用的同源文档地址
     * @throws IllegalStateException 配置读取失败或指定文档不存在
     */
    @NonNull
    private Map<String, Object> prepare() {
        EjSysProperties envEjSysProperties = getEnvEjSysProperties();
        Map<String, Object> properties = MapUtil.newLinkedHashMap();
        properties.put("knife4j.enable-aggregation", "true");
        properties.put("knife4j.nacos.enable", "true");
        List<Knife4jRouter> knife4jRouters = envEjSysProperties.getKnife4jNacosRouters();
        /*
         * 旧版原生路由可直接配置在应用中，不需要配置中心。声明过 Data ID 时仍然严格校验，
         * 不能在远端文档缺失时悄悄回退，导致目录中的服务与原配置不一致。
         */
        var environment = getConfigEnvironment();
        boolean localOnly = !environment.containsProperty("easy4j.data-ids")
                && !environment.containsProperty("easy4j.data-ids[0]")
                && (ListTs.isNotEmpty(knife4jRouters) || environment.containsProperty("knife4j.nacos.service-url")
                || environment.containsProperty("knife4j.nacos.routes[0].service-name")
                || environment.containsProperty("knife4j.nacos.routes[0].serviceName"));
        var config = localOnly ? NacosPropetiesParse.build(environment, false)
                : NacosPropetiesParse.forConfigClient(environment);
        if (!localOnly) {
            List<Knife4jRouter> remote = loadRoutes(config, properties);
            if (ListTs.isNotEmpty(remote)) {
                knife4jRouters = remote;
            }
        }
        if (ListTs.isNotEmpty(knife4jRouters)) {
            publishRoutes(config, properties, knife4jRouters);
        }
        return properties;
    }

    /**
     * 将多个 Data ID 中的路由按文档顺序追加，加载完毕或异常退出时均关闭客户端。
     *
     * @param config 已校验的配置中心连接和文档清单
     * @param properties 本次启动要合并的属性，后加载的同名键覆盖先前值
     * @return 文档中声明的全部 Easy4j 路由，空列表表示保留本地路由
     * @throws IllegalStateException 指定文档不存在或者读取、解析、关闭失败
     */
    private List<Knife4jRouter> loadRoutes(NacosPropetiesParse config, Map<String, Object> properties) {
        List<Knife4jRouter> newKnife4jRouters = ListTs.mutableListOf();
        var options = connection(config.getNacosConfigUrl(), config.getNacosConfigNameSpace(),
                config.getNacosConfigUsername(), config.getNacosConfigPassword());
        /*
         * Nacos 3 不再提供原先固定的 v2 配置接口。只做启动读取，不订阅、不遗留后台链接。
         * 关闭时的异常由资源块附加到原异常，保留第一次失败的根因。
         */
        try {
            var client = NacosFactory.createConfigService(options);
            try (AutoCloseable release = client::shutDown) {
                for (var item : config.getDataIds()) {
                    String dataId = item.getDataId();
                    String content = client.getConfig(dataId, item.getGroup(), 10000);
                    if (content == null) {
                        throw new IllegalStateException("缺少文档聚合配置 " + item.getGroup() + "@" + dataId);
                    }
                    var source = dataId.endsWith(".yaml") || dataId.endsWith(".yml")
                            ? StringConfigToPropertySourceUtils.parseYmlString(dataId, content)
                            : StringConfigToPropertySourceUtils.autoParse(dataId, content);
                    if (source == null) {
                        continue;
                    }
                    Map<String, Object> configMap = StringConfigToPropertySourceUtils.toMap(source);
                    ConfigCenterFactory.get(getConfigEnvironment()).change(toMapStringString(configMap));
                    new BootStrapSpecialVsResolve().handler(configMap, null);
                    properties.putAll(configMap);
                    /*
                     * 编号也用于下游认证。按每份文档的数组下标绑定，既不能依赖 HashMap 的遍历顺序，
                     * 也不能按字符串排序，否则下标 10 可能排在 2 之前，造成服务与凭据错配。
                     */
                    new Binder(ConfigurationPropertySources.from(source))
                            .bind("easy4j.knife4j-nacos-routers", Bindable.listOf(Knife4jRouter.class))
                            .ifBound(newKnife4jRouters::addAll);
                }
            }
        } catch (Exception failure) {
            throw new IllegalStateException("无法加载 Nacos 文档聚合配置", failure);
        }

        return newKnife4jRouters;
    }

    /**
     * 发布 Easy4j 路由对应的原生目录和 UI 地址。同名服务可分布在多个命名空间、分组和集群。
     *
     * @param config 当前应用的服务发现默认配置
     * @param properties 本次启动的聚合属性，按有效路由连续编号
     * @param routes 按用户声明顺序合并的非空路由列表
     */
    private void publishRoutes(NacosPropetiesParse config, Map<String, Object> properties, List<Knife4jRouter> routes) {
        Set<List<String>> published = new HashSet<>();
        for (Knife4jRouter router : routes) {
            RoutePathInfo route = parseRoutePath(router.getPath(), config);
            if (route == null || StrUtil.isBlank(route.getServiceName())) {
                continue;
            }
            String service = route.getServiceName();
            String cluster = StrUtil.blankToDefault(route.getCluster(), "");
            int index = published.size();
            if (!published.add(List.of(route.getNameSpaceId(), route.getGroupName(), service, cluster))) {
                continue;
            }
            String displayName = StrUtil.blankToDefault(route.getDisplayName(), service);
            String prefix = "knife4j.nacos.routes[" + index + "].";
            properties.put(prefix + "name", displayName);
            properties.put(prefix + "service-name", service);
            properties.put(prefix + "location", route.getLocationUrl());
            properties.put(prefix + "service-path", route.getContextPath());
            properties.put(prefix + "namespace-id", route.getNameSpaceId());
            properties.put(prefix + "group-name", route.getGroupName());
            if (StrUtil.isNotBlank(cluster)) {
                properties.put(prefix + "clusters", cluster);
            }
            /*
             * 页面只持有本地路由编号，服务地址每次从当前命名空间发现。
             */
            properties.put("springdoc.swagger-ui.urls[" + index + "].name", displayName);
            properties.put("springdoc.swagger-ui.urls[" + index + "].url", "/swagger-instance?group=" + index);
        }
    }


    /**
     * 按原有优先级注册派生值。未启用 Easy4j 引导源时使用最低优先级。
     *
     * @param environment 本次启动的环境
     * @param properties 本轮合并后的远端属性
     */
    private void overrideEnv(ConfigurableEnvironment environment, Map<String, Object> properties) {
        List<EjSysFieldInfo> allEjSysFieldInfoList = EjSysFieldInfo.getAllEjSysInfoList();
        Map<String, EjSysFieldInfo> stringEjSysFieldInfoMap = ListTs.mapOne(allEjSysFieldInfoList, EjSysFieldInfo::getSysConstantName);
        Set<String> strings = properties.keySet();
        Map<String,Object> sysMap = MapUtil.newHashMap();
        Map<String,Object> noSysMap = MapUtil.newHashMap();
        for (String key : strings) {
            Object o = properties.get(key);
            EjSysFieldInfo ejSysFieldInfo = stringEjSysFieldInfoMap.get(key);
            if(null == ejSysFieldInfo){
                noSysMap.put(key,o);
            }else{
                sysMap.put(key,o);
            }
        }
        MutablePropertySources propertySources = environment.getPropertySources();
        if (!propertySources.contains(FIRST_ENV_NAME)) {
            propertySources.addLast(new OriginTrackedMapPropertySource(getName(), properties, true));
            return;
        }
        if(!sysMap.isEmpty()){
            System.out.println(LogUtil.compact("success override nacos sys config keys:" + sysMap.keySet().size()));
            OriginTrackedMapPropertySource originTrackedMapPropertySource = new OriginTrackedMapPropertySource(getName(), sysMap, true);
            propertySources.addAfter(FIRST_ENV_NAME, originTrackedMapPropertySource);
        }
        if(!noSysMap.isEmpty()){
            System.out.println(LogUtil.compact("success override nacos nonsys config keys:" + noSysMap.keySet().size()));
            OriginTrackedMapPropertySource originTrackedMapPropertySource = new OriginTrackedMapPropertySource(getName() + "_2", noSysMap, true);
            propertySources.addBefore(FIRST_ENV_NAME, originTrackedMapPropertySource);
        }
    }


    /**
     * 解析“服务名?displayName::名称&amp;nameSpaceId::空间”形式的历史简写。
     * 路由显式配置优先，其次为服务发现配置，最后沿用公开模型的默认值。
     *
     * @param path 路由简写，允许为空
     * @param config 当前应用的服务发现默认配置
     * @return 解析后的路由，空输入返回空
     */
    private RoutePathInfo parseRoutePath(String path, NacosPropetiesParse config) {
        if (StrUtil.isBlank(path)) {
            return null;
        }
        RoutePathInfo route = new RoutePathInfo();
        route.setNameSpaceId(StrUtil.blankToDefault(config.getNacosDiscoveryNameSpace(), route.getNameSpaceId()));
        route.setGroupName(StrUtil.blankToDefault(config.getNacosDiscoveryGroup(), route.getGroupName()));
        String[] parts = path.split("\\?", 2);
        route.setServiceName(parts[0].strip());
        if (parts.length == 1) {
            return route;
        }
        /*
         * 只接受既有路由选项，避免通过属性名改变服务名或覆盖内部状态。
         */
        for (String option : ListTs.splitToList(parts[1], "&")) {
            String[] pair = option.split("::", 2);
            if (pair.length != 2 || StrUtil.isBlank(pair[1])) {
                continue;
            }
            String value = pair[1].strip();
            switch (pair[0]) {
                case "displayName" -> route.setDisplayName(value);
                case "locationUrl" -> route.setLocationUrl(value);
                case "contextPath" -> route.setContextPath(value);
                case "nameSpaceId", "namespaceId" -> route.setNameSpaceId(value);
                case "groupName" -> route.setGroupName(value);
                case "cluster" -> route.setCluster(value);
                default -> {
                    /*
                     * 历史配置允许携带其他扩展字段，聚合器跳过未知选项。
                     */
                }
            }
        }
        return route;
    }


    /**
     * 向配置中心发布前将属性值转换为字符串，忽略空值。
     *
     * @param configMap 原始属性，可以为空
     * @return 独立的可修改映射，输入为空时返回空映射
     */
    public Map<String, String> toMapStringString(Map<String, Object> configMap) {
        Map<@Nullable String, @Nullable String> res = MapUtil.newHashMap();
        if (configMap == null) return res;
        for (String s : configMap.keySet()) {
            Object o = configMap.get(s);
            if (o != null) {
                res.put(s, o.toString());
            }
        }
        return res;
    }



    /**
     * 单条文档路由的兼容模型，保留原有访问方法与 Nacos 默认命名空间和分组。
     * 每次解析创建一个实例，不在请求之间共享可变状态。
     */
    @Data
    public static class RoutePathInfo {
        private String serviceName;
        private String displayName;
        private String locationUrl = "/v3/api-docs";
        private String contextPath = "/";
        private String nameSpaceId = "public";
        private String groupName = "DEFAULT_GROUP";
        private String cluster;
    }
}
