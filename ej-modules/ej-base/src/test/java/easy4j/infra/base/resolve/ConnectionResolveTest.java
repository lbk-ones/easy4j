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
package easy4j.infra.base.resolve;

import easy4j.infra.base.properties.Config;
import easy4j.infra.base.properties.DataSourceProperties;
import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.*;

/**
 * 从引导属性、模块配置和旧接口验证连接简写，测试环境仅在各用例内使用。
 */
public class ConnectionResolveTest {

    /**
     * 验证旧方法仍按历史顺序返回列表，主库未设置凭据时不再拼出 null 字符串。
     */
    @Test
    public void retainsLegacyAccessorsAndHandlesAbsentCredentials() {
        assertEquals(List.of("db", "user", "a:b@c"), AbstractEasy4jResolve.splitUrl("db@user:a:b@c"));
        assertEquals("pass", AbstractEasy4jResolve.getUsername("db@pass"));
        assertEquals("pass", AbstractEasy4jResolve.getPassword("db@pass"));
        assertNull(AbstractEasy4jResolve.getUrl(null));
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("test",
                Map.of(SysConstant.DB_URL_STR_NEW, "jdbc:h2:mem:test")));
        try (var ignored = Easy4j.useEnvironment(env)) {
            assertEquals("jdbc:h2:mem:test", AbstractEasy4jResolve.getNormalDbUrl());
            assertEquals("jdbc:h2:mem:test", Easy4j.getDbUrl());
        }
    }

    /**
     * 复现 H2 的空密码被当成用户名的问题，同时验证动态库原有的分项优先级。
     */
    @Test
    public void handlesEmptyDatabasePasswordInBothBootstrapPhases() {
        Map<String, Object> map = MapUtil.newHashMap();
        map.put(SysConstant.DB_URL_STR_NEW, "jdbc:h2:mem:test@sa:");
        new BootStrapSpecialVsResolve().handler(map, null);
        assertEquals("jdbc:h2:mem:test", map.get(SysConstant.DB_URL_STR));
        assertEquals("sa", map.get(SysConstant.DB_USER_NAME));
        assertEquals("", map.get(SysConstant.DB_USER_PASSWORD));
        Properties properties = new Properties();
        properties.setProperty(SysConstant.DB_USER_PASSWORD, "old");
        new DataSourceUrlResolve().handler(properties, "jdbc:h2:mem:test@sa:");
        assertEquals("", properties.getProperty(SysConstant.DB_USER_PASSWORD));
        DataSourceProperties dynamic = new DataSourceProperties();
        dynamic.setUrl("jdbc:h2:mem:test@sa:");
        assertEquals("", dynamic.resolveConnection().password());
        dynamic.setPassword("override");
        assertEquals("override", dynamic.resolveConnection().password());
    }

    /**
     * 验证 Redis 单机和集群传递 ACL 用户名，兼容单段密码，并保留哨兵独立认证。
     */
    @Test
    public void mapsRedisAuthenticationByMode() {
        RedisPropertiesResolve resolver = new RedisPropertiesResolve();
        Map<String, Object> input = MapUtil.newHashMap();
        input.put(SysConstant.EASY4J_REDIS_URL, "cache@secret");
        Properties settings = new Properties();
        resolver.handler(settings, input);
        assertTrue(settings.isEmpty());
        input.put(SysConstant.EASY4J_REDIS_ENABLE, true);
        input.put(SysConstant.EASY4J_REDIS_CONNECTION_TYPE, "Single");
        resolver.handler(settings, input);
        assertEquals("6379", settings.getProperty(SysConstant.SPRING_REDIS_PORT));
        assertNull(settings.getProperty(SysConstant.SPRING_REDIS_USERNAME));
        assertEquals("secret", settings.getProperty(SysConstant.SPRING_REDIS_PASSWORD));
        input.put(SysConstant.EASY4J_REDIS_URL, "cache:6380@acl:p@ss:word");
        resolver.handler(settings, input);
        assertEquals("acl", settings.getProperty(SysConstant.SPRING_REDIS_USERNAME));
        assertEquals("p@ss:word", settings.getProperty(SysConstant.SPRING_REDIS_PASSWORD));

        settings.clear();
        input.put(SysConstant.EASY4J_REDIS_CONNECTION_TYPE, "Cluster");
        input.put(SysConstant.EASY4J_REDIS_URL, "one:6379,two:6379@acl:pass");
        resolver.handler(settings, input);
        assertEquals("one:6379,two:6379", settings.getProperty(SysConstant.SPRING_REDIS_CLUSTER_NODES));
        assertEquals("acl", settings.getProperty(SysConstant.SPRING_REDIS_USERNAME));

        settings.clear();
        input.put(SysConstant.EASY4J_REDIS_CONNECTION_TYPE, "Sentinel");
        input.put(SysConstant.EASY4J_REDIS_URL, "one:26379,two:26379@master:node");
        input.put(SysConstant.EASY4J_REDIS_SENTINEL_PASSWORD, "sentinel");
        resolver.handler(settings, input);
        assertEquals("master", settings.getProperty(SysConstant.SPRING_REDIS_SENTINEL_MASTER));
        assertEquals("node", settings.getProperty(SysConstant.SPRING_REDIS_PASSWORD));
        assertEquals("sentinel", settings.getProperty(SysConstant.SPRING_REDIS_SENTINEL_PASSWORD));
        assertNull(settings.getProperty(SysConstant.SPRING_REDIS_USERNAME));
    }

    /**
     * 验证 Nacos 配置中心、注册中心分别继承公共字段，不把内联密钥传给服务地址。
     */
    @Test
    public void mergesNacosScopesAndReadsMinioAndAdminEndpoints() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "easy4j.nacos-url", "one:8848,two:8848@common:shared",
                "easy4j.nacos-config-url", "config:8848@reader:p@ss:word",
                "easy4j.nacos-config-password", "old",
                "easy4j.nacos-discovery-username", "discovery",
                "easy4j.minio-url", "https://store:9000@key:secret",
                "easy4j.data-ids", "orders.yaml")));
        var nacos = NacosPropetiesParse.build(env, true);
        assertEquals("config:8848", nacos.getNacosConfigUrl());
        assertEquals("reader", nacos.getNacosConfigUsername());
        assertEquals("p@ss:word", nacos.getNacosConfigPassword());
        assertEquals("one:8848,two:8848", nacos.getNacosDiscoveryUrl());
        assertEquals("discovery", nacos.getNacosDiscoveryUsername());
        assertEquals("shared", nacos.getNacosDiscoveryPassword());
        assertEquals("https://store:9000", new Config().easyMinio(env).getBaseUrl());

        Properties settings = new Properties();
        BootAdminPropertiesResolve.get().handler(settings, "https://admin:8443/ui@admin:p@ss:");
        assertEquals("https://admin:8443/ui", settings.getProperty(SysConstant.SPRING_BOOT_ADMIN_URL));
        assertEquals("p@ss:", settings.getProperty(SysConstant.SPRING_BOOT_ADMIN_PASSWORD));
    }
}
