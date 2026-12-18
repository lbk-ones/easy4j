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
package io.github.lbkones.sauth.authentication;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.sauth.domain.SecurityUser;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.node.JsonNodeFactory;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 用固定时间验证内省响应的接受范围，无需外部授权服务器。
 */
class SauthOAuth2Test {
    /**
     * 同时校验受众、独立作用域、主体及生效区间，防止接受相似名称或过期凭据。
     */
    @Test
    void validatesClaimsAndBoundaries() {
        var settings = new SauthProperties.OAuth2();
        settings.setAudience("orders");
        settings.setRequiredScope("read");
        var claims = JsonNodeFactory.instance.objectNode();
        claims.put("active", true).put("sub", "lin").put("aud", "orders")
                .put("scope", "write read").put("nbf", 10).put("exp", 20);
        assertTrue(IntrospectionIdentityProvider.accepts(claims, settings, 10));
        assertFalse(IntrospectionIdentityProvider.accepts(claims, settings, 9));
        assertFalse(IntrospectionIdentityProvider.accepts(claims, settings, 20));
        claims.putArray("aud").add("other").add("orders");
        assertTrue(IntrospectionIdentityProvider.accepts(claims, settings, 19));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("scope", "read_all"), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("aud", "other"), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("sub", " "), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("sub", 1), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("aud", true), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().putNull("scope"), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("active", "true"), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("active", false), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(claims.deepCopy().put("exp", "bad"), settings, 15));
        assertFalse(IntrospectionIdentityProvider.accepts(null, settings, 15));
    }

    /**
     * 授权服务地址使用明文协议时，构造阶段就应失败。
     */
    @Test
    void refusesPlainHttp() {
        var settings = new SauthProperties.OAuth2();
        settings.setIntrospectionUri("http://localhost/token");
        settings.setClientId("example");
        settings.setClientSecret("test");
        settings.setAudience("orders");
        assertThrows(IllegalStateException.class, () -> new IntrospectionIdentityProvider(settings, null));
    }

    /**
     * 本地拦截内省 HTTP 请求，验证表单编码、客户端认证、主体与租户映射、异常声明及服务异常时的拒绝行为。
     */
    @Test
    void exchangesFormAndResolvesOnlyOneLocalSubject() {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try (var ddl = new DynamicDDL(db, null, SecurityUser.class)) {
            ddl.autoDDLByJavaClass(true);
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(false).setPrintSqlIs(false));
            var user = SecurityUser.of(null, "worker", "测试账号");
            user.setMapCode("external-1");
            orm.save(user, SecurityUser.class);

            var settings = new SauthProperties.OAuth2();
            settings.setIntrospectionUri("https://id.example.org/introspect");
            settings.setClientId("example");
            settings.setClientSecret("test");
            settings.setAudience("orders");
            var builder = RestClient.builder();
            var server = MockRestServiceServer.bindTo(builder).build();
            var provider = new IntrospectionIdentityProvider(settings, orm, builder.build());
            String response = """
                    {"active":true,"sub":"external-1","aud":"orders"}
                    """;
            server.expect(requestTo(settings.getIntrospectionUri()))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header("Authorization", "Basic ZXhhbXBsZTp0ZXN0"))
                    .andExpect(content().string("token=a%2Bb&token_type_hint=access_token"))
                    .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
            for (String tenant : new String[]{"1001", "\"1001\"", "1001.5", "null", "9999999999999999999"}) {
                server.expect(requestTo(settings.getIntrospectionUri())).andRespond(withSuccess(
                        response.replace("}", ",\"tenant_id\":" + tenant + "}"), MediaType.APPLICATION_JSON));
            }
            server.expect(requestTo(settings.getIntrospectionUri()))
                    .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
            server.expect(requestTo(settings.getIntrospectionUri()))
                    .andRespond(withSuccess("{", MediaType.APPLICATION_JSON));
            server.expect(requestTo(settings.getIntrospectionUri())).andRespond(withServerError());

            assertEquals("worker", provider.authenticate("a+b").getUsername());
            assertEquals(1001L, provider.authenticate("tenant").getTenantId());
            assertEquals(1001L, provider.authenticate("text").getTenantId());
            assertNull(provider.authenticate("decimal"));
            assertNull(provider.authenticate("null-tenant"));
            assertNull(provider.authenticate("overflow"));
            var duplicate = SecurityUser.of(null, "second", "重复主体");
            duplicate.setMapCode("external-1");
            orm.save(duplicate, SecurityUser.class);
            assertNull(provider.authenticate("duplicate"));
            assertNull(provider.authenticate("malformed"));
            assertNull(provider.authenticate("unavailable"));
            server.verify();
        } finally {
            db.shutdown();
        }
    }
}
