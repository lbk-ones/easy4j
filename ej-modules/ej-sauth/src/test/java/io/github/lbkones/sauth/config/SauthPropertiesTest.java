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

import io.github.lbkones.base.starter.env.Easy4j;
import org.junit.jupiter.api.Test;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.sauth.authentication.JWTUtils;
import io.github.lbkones.sauth.session.DbSessionStrategy;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

/**
 * 通过应用实际使用的绑定入口验证认证配置的默认值和嵌套属性。
 */
class SauthPropertiesTest {
    /**
     * 未启用认证时保持关闭，开启后固定账号、会话策略、口令集合与 OAuth2 可同时绑定。
     */
    @Test
    void bindsNestedAuthenticationOptions() {
        var env = new MockEnvironment();
        var defaults = Easy4j.getEjSysPropertiesFromEnv(env).getSauth();
        assertFalse(defaults.isEnabled());
        assertFalse(defaults.isServer());
        assertEquals("NACOS", defaults.getClientTransport().name());
        assertEquals("easy4j-ns-server", defaults.getRpcServiceName());
        assertFalse(defaults.isRbacEnabled());
        assertEquals("db", defaults.getSessionStorageType());
        assertEquals(10800, defaults.getSessionExpireTimeSeconds());
        assertEquals(600, defaults.getSessionRefreshTimeRemaining());
        assertFalse(defaults.getJwtSecret().isBlank());
        assertEquals("default", defaults.getUserImplType());
        assertEquals("Lax", defaults.getTokenUseCookieSameSite());
        assertTrue(defaults.getAccessTokens().isEmpty());

        env.withProperty("easy4j.sauth.enabled", "true")
                .withProperty("easy4j.sauth.server", "true")
                .withProperty("easy4j.sauth.register-to-nacos", "false")
                .withProperty("easy4j.sauth.client-transport", "ej-rpc")
                .withProperty("easy4j.sauth.rpc-service-name", "identity")
                .withProperty("easy4j.sauth.username", "worker")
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
        assertFalse(settings.isRegisterToNacos());
        assertEquals("EJ_RPC", settings.getClientTransport().name());
        assertEquals("identity", settings.getRpcServiceName());
        assertEquals("worker", settings.getUsername());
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
