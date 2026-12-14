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
package io.github.lbkones.seata;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SystemUtil;
import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.resolve.SeataServiceResolve;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.util.Properties;

/**
 * 将当前应用的事务组、TC 直连地址或 Nacos 连接转换为 Seata 启动参数。
 *
 * @author bokun.li
 * @date 2025/6/24
 */
public class Easy4jSeataEnvironment extends AbstractEasy4jEnvironment {
    public static final String SEATA_CONFIG_ENV_NAME = "easy4j-module-seata.properties";

    @Override
    public String getName() {
        return SEATA_CONFIG_ENV_NAME;
    }

    /**
     * 构造本次启动的 Seata 客户端属性，仅在使用 Nacos 注册中心时展开其连接配置。
     *
     * @return 供 Seata 读取的应用和注册中心参数
     */
    @Override
    public Properties getProperties() {
        try{
            ClassPathResource resource = new ClassPathResource("seata-git.properties");
            try (InputStream is = resource.getInputStream()) {
                Properties properties1 = new Properties();
                properties1.load(is);

                System.out.println(LogUtil.compact("current seata client version is "+properties1.getProperty("git.build.version")));
            }
        } catch (Exception ignored) {
        }
        String serverName = getEnvProperty(SysConstant.EASY4J_SERVER_NAME);
        Properties properties = new Properties();
        properties.setProperty("seata.application-id", serverName);
        properties.setProperty("seata.tcc.fence.log-table-name", "sys_tcc_fence_log");
        properties.setProperty("seata.transport.thread-factory.boss-thread-size", String.valueOf(Runtime.getRuntime().availableProcessors()));
        // linux use epoll modal
        if (SystemUtil.getOsInfo().isLinux()) {
            properties.setProperty("seata.transport.server", "native");
        }
        boolean easyDev = getEnvProperty(SysConstant.EASY4J_DEV, boolean.class);
        if (easyDev) {
            properties.setProperty("seata.log.exception-rate", "100");
        } else {
            properties.setProperty("seata.log.exception-rate", "10");
        }

        var environment = getConfigEnvironment();
        var settings = getEnvEjSysProperties();
        String registryType = StrUtil.firstNonBlank(environment.getProperty("seata.registry.type"),
                settings.getSeataRegistryType(), "file");
        properties.putAll(SeataServiceResolve.defaults(environment, settings, registryType));
        if (StrUtil.equalsIgnoreCase("nacos", registryType)) {
            NacosPropetiesParse build = NacosPropetiesParse.build(this.getConfigEnvironment(), false);
            /*
             * 允许事务协调器使用独立的 Nacos。未指定的字段继续复用应用的公共配置。
             */
            ConnectionString registry = ConnectionString.parse(getEnvProperty(SysConstant.EASY4J_SEATA_NACOS_URL))
                    .withDefaults(build.getNacosUsername(), build.getNacosPassword());
            setProperties(properties, "seata.registry.nacos.cluster", getEnvProperty(SysConstant.EASY4J_SEATA_NACOS_CLUSTER));
            setProperties(properties, "seata.registry.nacos.group", build.getNacosGroup());
            setProperties(properties, "seata.registry.nacos.server-addr",
                    StrUtil.blankToDefault(registry.url(), build.getNacosUrl()));
            setProperties(properties, "seata.registry.nacos.username", registry.username());
            setProperties(properties, "seata.registry.nacos.password", registry.password());
            setProperties(properties, "seata.registry.nacos.namespace", build.getNacosNamespace());
            properties.setProperty("seata.registry.nacos.application", "seata-server");
        }
        return properties;
    }

    @Override
    public boolean isSkip() {
        return !getEnvProperty(SysConstant.EASY4J_SEATA_ENABLE, boolean.class);
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
//        String normalDbUrl = getNormalDbUrl();
//        String url = getUrl(normalDbUrl);
//        String username = getUsername(normalDbUrl);
//        String password = getPassword(normalDbUrl);
//        String driverClassNameByUrl = SqlType.getDriverClassNameByUrl(url);
//        try (HikariDataSource hikariDataSource = new HikariDataSource()) {
//            hikariDataSource.setJdbcUrl(url);
//            hikariDataSource.setUsername(username);
//            hikariDataSource.setPassword(password);
//            hikariDataSource.setDriverClassName(driverClassNameByUrl);
//            DBAccessFactory.INIT_DB_FILE_PATH.add("db/fence");
//            DBAccessFactory.getDBAccess(hikariDataSource);
//        }
    }
}
