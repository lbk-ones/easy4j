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

import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.base.properties.SauthProperties;
import org.junit.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * 通过运行期入口验证模块配置的绑定范围和刷新边界。
 * 每个用例独立管理环境，退出作用域时恢复调用线程原来的应用。
 */
public class ModulePropertiesTest {

    /**
     * 验证局部绑定不会遍历无关模块。先修改已有属性源，再替换和移除，检查默认值与错误恢复。
     */
    @Test
    public void readsOnlySelectedSectionsAfterEachChange() {
        var env = new StandardEnvironment();
        var sources = env.getPropertySources();
        var values = new HashMap<String, Object>();
        values.put("easy4j.server-port", "invalid");
        values.put("easy4j.console.maxPageSize", "${limit}");
        values.put("limit", 51);
        values.put("easy4j.code-gen.enable-basic-auth", true);
        values.put("easy4j.request-log.batch.size", 7);
        values.put("easy4j.encryption.enabled", true);
        values.put("easy4j.sauth.accounts[0].username", "viewer");
        values.put("easy4j.rpc.client.port", 18081);
        values.put("easy4j.disabled.db.autoddl", true);
        values.put("easy4j.data-source-url", "jdbc:h2:mem:one");
        sources.addFirst(new MapPropertySource("options", values));
        ConfigurationPropertySources.attach(env);
        try (var ignored = Easy4j.useEnvironment(env)) {
            /*
             * 完整绑定必须失败，以免用例在恢复全局读取后仍然通过。
             */
            assertThrows(BindException.class, Easy4j::getEjSysProperties);
            assertEquals(51, Easy4j.getConsoleProperties().getMaxPageSize());
            assertTrue(Easy4j.getCodeGenProperties().isEnableBasicAuth());
            assertEquals(7, EjLogProperties.current().getBatch().getSize());
            assertTrue(Easy4j.getEncryptionPropertiesFromEnv(null).isEnabled());
            assertTrue(Easy4j.getSauthProperties().isEnabled());
            assertEquals(Integer.valueOf(18081), Easy4j.getRpcPropertiesFromEnv(env).getClient().getPort());
            assertTrue(Easy4j.getDisabledPropertiesFromEnv(env).getDb().isAutoddl());
            assertEquals("jdbc:h2:mem:one", Easy4j.getDataSourceUrlFromEnv(env));

            values.put("limit", 26);
            values.put("easy4j.code-gen.enable-basic-auth", false);
            values.put("easy4j.sauth.enabled", "invalid");
            assertEquals(26, Easy4j.getConsoleProperties().getMaxPageSize());
            assertFalse(Easy4j.getCodeGenProperties().isEnableBasicAuth());
            assertThrows(BindException.class, Easy4j::getSauthProperties);

            sources.replace("options", new MapPropertySource("options", Map.of(
                    "easy4j.sauth.enabled", false, "easy4j.console.max-page-size", 14)));
            assertFalse(Easy4j.getSauthProperties().isEnabled());
            assertEquals(14, Easy4j.getConsoleProperties().getMaxPageSize());
            assertFalse(Easy4j.getEncryptionPropertiesFromEnv(env).isEnabled());
            assertFalse(Easy4j.getDisabledPropertiesFromEnv(null).getDb().isAutoddl());
            assertNull(Easy4j.getDataSourceUrlFromEnv(env));
            sources.remove("options");
            assertEquals(new EjSysProperties().getConsole().getMaxPageSize(),
                    Easy4j.getConsoleProperties().getMaxPageSize());
            assertEquals(new EjLogProperties().getBatch().getSize(), EjLogProperties.current().getBatch().getSize());
        }
    }

    /**
     * 验证完整绑定和认证单独绑定的缺省密钥在同一应用内相同，显式指定的环境优先于当前线程。
     */
    @Test
    public void sharesGeneratedSecretOnlyWithinTheOwningEnvironment() {
        var first = new StandardEnvironment();
        var second = new StandardEnvironment();
        for (var env : new StandardEnvironment[]{first, second}) {
            env.getPropertySources().addFirst(new MapPropertySource("account",
                    Map.of("easy4j.sauth.accounts[0].username", "viewer")));
        }
        try (var ignored = Easy4j.useEnvironment(first)) {
            var secret = Easy4j.getEjSysProperties().getSauth().getJwtSecret();
            assertEquals(secret, Easy4j.getSauthProperties().getJwtSecret());
            var other = Easy4j.getSauthPropertiesFromEnv(second).getJwtSecret();
            assertNotEquals(secret, other);
            assertEquals(other, Easy4j.getEjSysPropertiesFromEnv(second).getSauth().getJwtSecret());
            /*
             * 显式密钥具有更高优先级，移除临时覆盖后仍使用本应用原先的缺省密钥。
             */
            first.getPropertySources().addFirst(new MapPropertySource("override",
                    Map.of("easy4j.sauth.jwt-secret", "test-override")));
            assertEquals("test-override", Easy4j.getSauthProperties().getJwtSecret());
            first.getPropertySources().remove("override");
            assertEquals(secret, Easy4j.getSauthProperties().getJwtSecret());
        }
    }

    /**
     * 验证直接注入的根对象和模块对象沿用完整绑定的覆盖顺序，移除后再读取分项。
     */
    @Test
    public void respectsProgrammaticObjectsAndTheirRemoval() {
        var env = new StandardEnvironment();
        var sources = env.getPropertySources();
        var root = new EjSysProperties();
        var sauth = new SauthProperties();
        sources.addFirst(new MapPropertySource("root", Map.of("easy4j", root)));
        sources.addFirst(new MapPropertySource("module", Map.of("easy4j.sauth", sauth)));
        sources.addFirst(new MapPropertySource("individual", Map.of("easy4j.sauth.enabled", true)));
        ConfigurationPropertySources.attach(env);
        try (var ignored = Easy4j.useEnvironment(env)) {
            assertSame(root.getSauth(), Easy4j.getSauthProperties());
            assertSame(root.getConsole(), Easy4j.getConsoleProperties());
            assertSame(root.getRequestLog(), EjLogProperties.current());
            assertSame(root.getRpc(), Easy4j.getRpcPropertiesFromEnv(env));
            sources.remove("root");
            assertSame(sauth, Easy4j.getSauthProperties());
            assertFalse(Easy4j.getSauthProperties().isEnabled());
            sources.remove("module");
            assertTrue(Easy4j.getSauthProperties().isEnabled());
        }
    }

    /**
     * 对照原有启动路径，验证注册连接的默认值、专用分组、命名空间和凭据隔离规则。
     */
    @Test
    public void keepsRegistrationOverridesConsistentWithStartup() {
        var env = new StandardEnvironment();
        var values = new HashMap<String, Object>();
        env.getPropertySources().addFirst(new MapPropertySource("registry", values));
        var module = new RpcProperties.Nacos();
        for (var prefix : new String[]{"easy4j.nacos-config-", "easy4j.nacos-discovery-", "easy4j.nacos-"}) {
            /*
             * 仅配置中心有地址时应复用该连接。后续添加发现连接时必须优先使用发现配置。
             */
            values.put(prefix + "url", "localhost:8848");
            values.put(prefix + "username", "viewer");
            values.put(prefix + "password", "test-only");
            values.put(prefix + "namespace", prefix);
            values.put(prefix + "group", prefix);
            var expected = NacosPropetiesParse.forRegistry(Easy4j.getEjSysPropertiesFromEnv(env), module);
            var actual = NacosPropetiesParse.forRegistryFromEnv(env, module);
            assertEquals(expected.getServerAddr(), actual.getServerAddr());
            assertEquals(expected.getNamespace(), actual.getNamespace());
            assertEquals(expected.getGroup(), actual.getGroup());
            assertEquals(expected.getUsername(), actual.getUsername());
            assertEquals(expected.getPassword(), actual.getPassword());
        }
        module.setServerAddr("localhost:8849");
        var separate = NacosPropetiesParse.forRegistryFromEnv(env, module);
        assertNull(separate.getUsername());
        assertNull(separate.getPassword());
    }
}
