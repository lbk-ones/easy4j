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
package io.github.lbkones.sauth.config;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.EventPublisher;
import io.github.lbkones.context.event.NacosServicesRegisterEvent;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.sauth.enums.SecuritySessionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.BindException;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.sauth.authentication.JWTUtils;
import io.github.lbkones.sauth.session.DbSessionStrategy;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.env.MockPropertySource;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 通过应用实际使用的绑定入口验证认证配置的默认值和嵌套属性。
 */
class SauthPropertiesTest {
    /**
     * 默认关闭认证且不配置固定账号，开启后会话策略、口令集合与 OAuth2 可同时绑定。
     */
    @Test
    void bindsNestedAuthenticationOptions() {
        var env = new MockEnvironment();
        var defaults = Easy4j.getEjSysPropertiesFromEnv(env).getSauth();
        assertFalse(defaults.isEnabled());
        assertFalse(defaults.isServer());
        assertTrue(defaults.isRegisterToNacos());
        assertEquals("", defaults.getApiPrefix());
        assertEquals("NACOS", defaults.getClientTransport().name());
        assertEquals("easy4j-ns-server", defaults.getRpcServiceName());
        assertFalse(defaults.isRbacEnabled());
        assertEquals("db", defaults.getSessionStorageType());
        assertEquals("default", defaults.getSessionRepeatStrategy());
        assertEquals(10800, defaults.getSessionExpireTimeSeconds());
        assertEquals(600, defaults.getSessionRefreshTimeRemaining());
        assertFalse(defaults.getJwtSecret().isBlank());
        assertEquals("default", defaults.getUserImplType());
        assertNull(defaults.getAccounts());
        assertEquals("Lax", defaults.getTokenUseCookieSameSite());
        assertTrue(defaults.getAccessTokens().isEmpty());

        env.withProperty("easy4j.sauth.enabled", "true")
                .withProperty("easy4j.sauth.server", "true")
                .withProperty("easy4j.sauth.api-prefix", " api/v1.1/ ")
                .withProperty("easy4j.sauth.register-to-nacos", "false")
                .withProperty("easy4j.sauth.client-transport", "ej-rpc")
                .withProperty("easy4j.sauth.rpc-service-name", "identity")
                .withProperty("easy4j.sauth.session-storage-type", "redis")
                .withProperty("easy4j.sauth.session-expire-time-seconds", "900")
                .withProperty("easy4j.sauth.session-refresh-time-remaining", "90")
                .withProperty("easy4j.sauth.jwt-secret", "test-only-signing-key")
                .withProperty("easy4j.sauth.access-tokens[0].token", "test-value")
                .withProperty("easy4j.sauth.token-use-cookie-httponly", "true")
                .withProperty("easy4j.sauth.rbac-enabled", "true")
                .withProperty("easy4j.sauth.oauth2.audience", "orders");
        var settings = Easy4j.getEjSysPropertiesFromEnv(env).getSauth();
        assertTrue(settings.isEnabled());
        assertTrue(settings.isServer());
        assertEquals("/api/v1.1", settings.getApiPrefix());
        assertFalse(settings.isRegisterToNacos());
        assertEquals("EJ_RPC", settings.getClientTransport().name());
        assertEquals("identity", settings.getRpcServiceName());
        assertEquals("redis", settings.getSessionStorageType());
        assertEquals(900, settings.getSessionExpireTimeSeconds());
        assertEquals(90, settings.getSessionRefreshTimeRemaining());
        assertEquals("test-only-signing-key", settings.getJwtSecret());
        assertEquals("test-value", settings.getAccessTokens().get(0).getToken());
        assertTrue(settings.isTokenUseCookieHttponly());
        assertTrue(settings.isRbacEnabled());
        assertEquals("orders", settings.getOauth2().getAudience());
    }

    /**
     * 区分列表是否存在与当前应用是否使用本地固定账号。显式空列表仍进入固定账号启动校验。
     *
     * @param accounts 是否显式提供列表
     * @param enabled 认证开关，空值表示未配置
     * @param server 本地认证服务开关，空值表示未配置
     * @param local 是否应加载本地固定账号
     */
    @ParameterizedTest
    @CsvSource({"false,,,false", "false,true,true,false", "true,,,true", "true,true,true,true",
            "true,false,,false", "true,,false,false", "true,false,false,false"})
    void distinguishesConfiguredAndActiveFixedAccounts(boolean accounts, Boolean enabled, Boolean server,
                                                        boolean local) {
        var env = new MockEnvironment();
        if (enabled != null) env.setProperty("easy4j.sauth.enabled", enabled.toString());
        if (server != null) env.setProperty("easy4j.sauth.server", server.toString());
        if (accounts) {
            env.getPropertySources().addFirst(new MockPropertySource("explicit-list")
                    .withProperty("easy4j.sauth.accounts", List.of()));
        }
        var settings = Easy4j.getEjSysPropertiesFromEnv(env).getSauth();
        assertEquals(accounts, settings.hasFixedAccounts());
        assertEquals(local, settings.useFixedAccounts());
        assertEquals(accounts ? "jvm-memory" : "db", settings.getSessionStorageType());
        assertEquals(accounts ? "new" : "default", settings.getSessionRepeatStrategy());
        assertEquals(!accounts, settings.isRegisterToNacos());
    }

    /**
     * 分别覆盖固定账号默认值，确认显式布尔值和会话存储不会被列表绑定顺序覆盖。
     * 认证服务的注册事件只在显式开启后发布。
     */
    @Test
    void defaultsToLocalMemoryAndHonorsExplicitOptions() {
        var env = new MockEnvironment().withProperty("easy4j.sauth.accounts[0].username", "alice")
                .withProperty("easy4j.sauth.accounts[0].password", "test-only")
                .withProperty(SysConstant.EASY4J_SERVER_PORT, "8080");
        var config = new Config();
        config.eventPublisher = mock(EventPublisher.class);
        try (var ignored = Easy4j.useEnvironment(env)) {
            var local = Easy4j.getEjSysProperties().getSauth();
            assertTrue(local.hasFixedAccounts());
            assertTrue(local.useFixedAccounts());
            assertTrue(local.isEnabled());
            assertTrue(local.isServer());
            assertFalse(local.isRegisterToNacos());
            assertEquals("jvm-memory", local.getSessionStorageType());
            assertEquals("new", local.getSessionRepeatStrategy());
            config.run();
            verifyNoInteractions(config.eventPublisher);

            env.setProperty("easy4j.sauth.register-to-nacos", "true");
            config.run();
            verify(config.eventPublisher).publishEvent(any(NacosServicesRegisterEvent.class));
            env.setProperty("easy4j.sauth.session-storage-type", "redis");
            env.setProperty("easy4j.sauth.session-repeat-strategy", "default");
            env.setProperty("easy4j.redis-enable", "true");
            assertEquals(SecuritySessionType.REDIS, SauthSqlFileSpi.sessionType(Easy4j.getEjSysProperties()));
            env.setProperty("easy4j.sauth.enabled", "false");
            env.setProperty("easy4j.sauth.server", "false");
            var overridden = Easy4j.getEjSysProperties().getSauth();
            assertTrue(overridden.hasFixedAccounts());
            assertFalse(overridden.useFixedAccounts());
            assertFalse(overridden.isEnabled());
            assertFalse(overridden.isServer());
            assertTrue(overridden.isRegisterToNacos());
            assertEquals("redis", overridden.getSessionStorageType());
            assertEquals("default", overridden.getSessionRepeatStrategy());
        }
    }

    /**
     * 显式显示名不随登录名变化，未指定时按当前账号取值。空串和空格同样属于显式配置。
     *
     * @param displayName 在登录名前绑定的显示名
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "  运维人员  "})
    void usesLoginNameOnlyWhenDisplayNameIsAbsent(String displayName) {
        var env = new MockEnvironment()
                .withProperty("easy4j.sauth.accounts[0].username-cn", displayName)
                .withProperty("easy4j.sauth.accounts[0].username", "operator")
                .withProperty("easy4j.sauth.accounts[1].username", "  viewer  ");
        var accounts = Easy4j.getEjSysPropertiesFromEnv(env).getSauth().getAccounts();
        var first = accounts.get(0);
        var second = accounts.get(1);
        assertEquals(displayName, first.getUsernameCn());
        assertEquals("viewer", second.getUsernameCn());
        first.setUsername("other");
        second.setUsername("  visitor  ");
        assertEquals(displayName, first.getUsernameCn());
        assertEquals("visitor", second.getUsernameCn());
    }

    /**
     * 空白及根目录都表示沿用未加前缀的认证路径。
     *
     * @param prefix 配置的空路径
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "/"})
    void keepsDefaultApiPaths(String prefix) {
        var env = new MockEnvironment().withProperty("easy4j.sauth.api-prefix", prefix);
        assertEquals("", Easy4j.getEjSysPropertiesFromEnv(env).getSauth().getApiPrefix());
    }

    /**
     * 登录路径必须是固定路径，禁止重复斜杠、目录跳转、动态匹配和 URL 参数。
     *
     * @param prefix 不合法的前缀
     */
    @ParameterizedTest
    @ValueSource(strings = {"//host", "/api//v1", "/../v1", "/api/.", "/api/**", "/{version}", "/api?x=1", "https://test"})
    void rejectsInvalidApiPrefix(String prefix) {
        var env = new MockEnvironment().withProperty("easy4j.sauth.api-prefix", prefix);
        assertThrows(BindException.class, () -> Easy4j.getEjSysPropertiesFromEnv(env));
    }

    /**
     * 用相同的账号配置模拟不同应用或重启前后的应用环境。
     *
     * @return 未指定签名密钥的独立环境
     */
    private MockEnvironment accountEnvironment() {
        return new MockEnvironment().withProperty("easy4j.sauth.accounts[0].username", "alice")
                .withProperty("easy4j.sauth.accounts[0].password", "test-only")
                .withProperty("easy4j.disabled.db.autoddl", "true");
    }

    /**
     * 手动构造配置时，固定账号的密钥只在当前对象内复用。清除列表后恢复普通模式默认值。
     */
    @Test
    void scopesUnboundSecretToItsSettings() {
        var settings = new SauthProperties();
        String original = settings.getJwtSecret();
        var other = new SauthProperties();
        assertTrue(original.equals(other.getJwtSecret()));
        var accounts = List.of(new SauthProperties.FixedAccount());
        settings.setAccounts(accounts);
        other.setAccounts(accounts);
        String generated = settings.getJwtSecret();
        assertTrue(generated.equals(settings.getJwtSecret()));
        assertFalse(generated.equals(original));
        assertFalse(generated.equals(other.getJwtSecret()));
        settings.setJwtSecret("explicit-test-key");
        assertTrue("explicit-test-key".equals(settings.getJwtSecret()));
        settings.setJwtSecret(null);
        assertTrue(generated.equals(settings.getJwtSecret()));
        settings.setAccounts(null);
        assertTrue(original.equals(settings.getJwtSecret()));
    }

    /**
     * 同一环境并发绑定、Spring 注入和手动读取应得到同一把密钥。自动生成的值不写回环境。
     */
    @Test
    void sharesGeneratedSecretWithSpringInOneEnvironment() {
        var env = accountEnvironment();
        var keys = IntStream.range(0, 12).parallel()
                .mapToObj(i -> Easy4j.getEjSysPropertiesFromEnv(env).getSauth().getJwtSecret())
                .distinct().toList();
        assertEquals(1, keys.size());
        String key = keys.get(0);
        assertEquals(64, key.length());
        assertFalse(key.equals(new SauthProperties().getJwtSecret()));
        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(env);
            context.register(io.github.lbkones.base.properties.Config.class);
            context.refresh();
            var bean = context.getBean(EjSysProperties.class).getSauth();
            assertTrue(key.equals(bean.getJwtSecret()));
            assertNull(env.getProperty("easy4j.sauth.jwt-secret"));
        }
    }

    /**
     * 固定账号的自动密钥只在原应用内有效，显式配置后立即优先，并可由新环境验证同一令牌。
     */
    @Test
    void verifiesFixedAccountTokensAcrossRebindingAndRestarts() {
        var first = accountEnvironment();
        var restarted = accountEnvironment();
        String shared = "explicit-test-only-key-for-both-environments";
        try (var ignored = Easy4j.useEnvironment(first);
             var storage = mockStatic(OrmInternal.class)) {
            storage.when(OrmInternal::getNoTransactionOrm).thenReturn(mock(IDBAccess.class));
            String localToken = JWTUtils.genJwtToken("alice", "安", 4102444800000L, null);
            assertTrue(JWTUtils.verify(localToken, null));
            var other = Easy4j.getEjSysPropertiesFromEnv(restarted).getSauth();
            assertFalse(JWTUtils.verify(localToken, other.getJwtSecret()));
            try (var next = Easy4j.useEnvironment(restarted)) {
                assertFalse(JWTUtils.verify(localToken, null));
            }
            /*
             * 同一环境重新绑定时也要尊重显式占位符，不能继续沿用自动生成的值。
             */
            first.withProperty("TEST_SECRET", shared).withProperty("easy4j.sauth.jwt-secret", "${TEST_SECRET}");
            assertFalse(JWTUtils.verify(localToken, null));
            String sharedToken = JWTUtils.genJwtToken("alice", "安", 4102444800000L, null);
            assertTrue(JWTUtils.verify(sharedToken, shared));
            restarted.setProperty("easy4j.sauth.jwt-secret", shared);
            try (var next = Easy4j.useEnvironment(restarted)) {
                assertTrue(JWTUtils.verify(sharedToken, null));
            }
        }
    }

    /**
     * 在当前线程绑定独立配置，验证签发与验签都使用认证密钥，显式传入的密钥仍然优先。
     */
    @Test
    void signsAndVerifiesWithNestedSecret() {
        String configured = "configured-test-key-for-sauth-signing";
        String explicit = "explicit-test-key-for-sauth-signing";
        var env = new MockEnvironment().withProperty("easy4j.sauth.jwt-secret", configured);
        /*
         * 首次生成 JWT 的唯一编号会触发雪花节点注册，将数据库访问限定在当前测试线程内。
         */
        try (var ignored = Easy4j.useEnvironment(env);
             var storage = mockStatic(OrmInternal.class)) {
            var db = mock(IDBAccess.class);
            storage.when(OrmInternal::getNoTransactionOrm).thenReturn(db);
            String token = JWTUtils.genJwtToken("lin", "林", 4102444800000L, null);
            assertTrue(JWTUtils.verify(token, configured));
            assertFalse(JWTUtils.verify(token, explicit));
            assertEquals("lin", JWTUtils.readVerifiedClaims(token).get(JWTUtils.JWT_USER_NAME_KEY));

            String other = JWTUtils.genJwtToken("lin", "林", 4102444800000L, explicit);
            assertTrue(JWTUtils.verify(other, explicit));
            assertFalse(JWTUtils.verify(other, null));
        }
    }

    /**
     * 只执行容器刷新，不执行启动运行器，确认首个访问管理接口的请求已有全部认证表可用。
     */
    @Test
    void initializesStorageBeforeApplicationRunners() {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try (var context = new GenericApplicationContext()) {
            context.setEnvironment(new MockEnvironment()
                    .withProperty("easy4j.sauth.enabled", "true")
                    .withProperty("easy4j.sauth.server", "true")
                    .withProperty("easy4j.sauth.rbac-enabled", "true"));
            context.getBeanFactory().registerSingleton("dataSource", db);
            context.getBeanFactory().registerSingleton("sessionStrategy", new DbSessionStrategy());
            context.registerBean(SmartInitializingSingleton.class,
                    () -> new Config().sauthSchemaInitialization(context));
            context.refresh();
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(false));
            assertEquals(16, orm.queryMapListBySql("""
                    select table_name from information_schema.tables
                    where table_schema = 'PUBLIC' and table_name like 'SYS_SEC_%'
                    """, false).size());
        } finally {
            db.shutdown();
        }
    }
}
