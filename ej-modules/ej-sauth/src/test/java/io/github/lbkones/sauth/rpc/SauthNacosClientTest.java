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
package io.github.lbkones.sauth.rpc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.i18n.I18nUtils;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.sca.Easy4jNacosInvokerApi;
import io.github.lbkones.context.api.sca.NacosInvokeDto;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.controller.IdentityController;
import io.github.lbkones.sauth.controller.SAuthController;
import io.github.lbkones.sauth.core.NacosInvokerApi;
import io.github.lbkones.sauth.core.loadauthority.LoadAuthorityByRpcDefault;
import io.github.lbkones.sauth.core.loaduser.LoadUserByRpcDefault;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.core.type.TypeReference;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 校验 Nacos 首次登录顺序、服务端身份边界，以及原有内部查询的请求缓存。
 */
class SauthNacosClientTest {

    /**
     * 首次用户查询必须直接返回本次结果。已命中的权限集合不能被空集合替换。
     */
    @Test
    void returnsFetchedAccountAndCachedGrants() {
        var context = mock(SecurityContext.class);
        var http = mock(Easy4jNacosInvokerApi.class);
        var users = new LoadUserByRpcDefault();
        var grants = new LoadAuthorityByRpcDefault();
        ReflectionTestUtils.setField(users, "securityContext", context);
        ReflectionTestUtils.setField(grants, "securityContext", context);
        try (var nacos = mockStatic(NacosInvokerApi.class); var messages = mockStatic(I18nUtils.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            nacos.when(NacosInvokerApi::getEasy4jNacosInvokerApi).thenReturn(http);
            nacos.when(() -> NacosInvokerApi.readData(anyString(), any())).thenCallRealMethod();
            when(http.post(any())).thenReturn("""
                    {"code":"0","data":{"username":"lin","userId":42}}
                    """);
            var loaded = users.loadUserByUserName(SecurityUser.of(42L, "lin", "测试"));
            assertEquals(42L, loaded.getUserId());
            verify(context).setUser("lin", loaded);
            var cached = Set.of(new SecurityAuthority());
            when(context.getAuthority("lin")).thenReturn(cached);
            assertEquals(cached, grants.loadSecurityAuthoritiesByUsername("lin"));
            verify(http, never()).get(any());
            /*
             * 真实上下文用 null 表示未查询，空集合则表示已经确认用户没有授权。
             * Mockito 会默认返回空集合，这里显式模拟另一个账号首次读取。
             */
            when(context.getAuthority("other")).thenReturn(null);
            when(http.get(any())).thenReturn("""
                    {"code":"0","data":[{"authorityCode":"order:read","enabled":true}]}
                    """);
            assertEquals("order:read", grants.loadSecurityAuthoritiesByUsername("other").iterator().next().getAuthorityCode());
            SecuritySession session = NacosInvokerApi.readData("""
                    {"code":"0","data":{"username":"lin","sessionId":11}}
                    """, new TypeReference<SecuritySession>() {});
            assertEquals(11L, session.getSessionId());
        }
    }

    /**
     * 复现首次登录被会话查询拦截的场景。首次请求只能使用密码登录入口，
     * 取得令牌后才能查询受保护的身份，并且两个请求都不能透传调用方的身份。
     */
    @Test
    void logsInBeforeLoadingProtectedIdentity() {
        var context = mock(Easy4jContext.class);
        var http = mock(Easy4jNacosInvokerApi.class);
        when(context.get(Easy4jNacosInvokerApi.class)).thenReturn(http);
        var client = new NacosSauthRpc(context);
        try (var messages = mockStatic(I18nUtils.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            when(http.post(any())).thenReturn("""
                    {"code":"0","data":{"username":"lin","token":"issued","roles":["operator"]}}
                    """, """
                    {"code":"0","data":{"username":"lin","token":"issued","expiresAt":"4102444800000",
                     "authorities":[{"authorityCode":"order:read","enabled":true}]}}
                    """);
            var identity = client.login("lin", "test-only", null, null, "browser", "mobile");
            assertEquals("order:read", identity.getAuthorities().get(0).getAuthorityCode());
            assertEquals(4102444800000L, identity.getExpiresAt());
            var calls = ArgumentCaptor.forClass(NacosInvokeDto.class);
            verify(http, times(2)).post(calls.capture());
            var first = calls.getAllValues().get(0);
            assertEquals("/sauth/login", first.getPath());
            assertTrue(first.isResetHeader());
            assertTrue(first.isJson());
            assertFalse(first.getHttpHeaders().containsHeader(SysConstant.X_ACCESS_TOKEN));
            assertFalse(first.getHttpHeaders().containsHeader(HttpHeaders.COOKIE));
            var input = assertInstanceOf(IdentityController.Login.class, first.getBody());
            assertEquals("lin", input.username());
            assertEquals("test-only", input.password());
            assertFalse(input.toString().contains("test-only"));
            var next = calls.getAllValues().get(1);
            assertEquals(Config.AUTH_SERVER_NAME, next.getServerName());
            assertEquals(SysConstant.NACOS_AUTH_GROUP, next.getGroup());
            assertEquals("/sauth/remote/identity", next.getPath());
            assertNull(next.getBody());
            assertTrue(next.isResetHeader());
            assertEquals("issued", next.getHttpHeaders().getFirst(SysConstant.X_ACCESS_TOKEN));
            assertEquals("X-Access-Token=issued", next.getHttpHeaders().getFirst(HttpHeaders.COOKIE));
            verifyNoMoreInteractions(http);
        }
    }

    /**
     * 配置前缀后，登录与退出调用业务路径，身份校验和续期仍走原有的内部服务路径。
     */
    @Test
    void prefixesOnlyBusinessEndpoints() {
        var env = new MockEnvironment().withProperty("easy4j.sauth.api-prefix", "gateway/v2/");
        var context = mock(Easy4jContext.class);
        var http = mock(Easy4jNacosInvokerApi.class);
        when(context.get(Easy4jNacosInvokerApi.class)).thenReturn(http);
        try (var ignored = Easy4j.useEnvironment(env); var messages = mockStatic(I18nUtils.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            String result = """
                    {"code":"0","data":{"username":"lin","token":"issued","expiresAt":"4102444800000"}}
                    """;
            when(http.post(any())).thenReturn(result, result, result, """
                    {"code":"0","data":true}
                    """);
            var client = new NacosSauthRpc(context);
            assertEquals("issued", client.login("lin", "test-only", null, null, null, null).getToken());
            assertEquals(4102444800000L, client.refresh("issued", 30));
            assertTrue(client.revoke("issued"));
            var calls = ArgumentCaptor.forClass(NacosInvokeDto.class);
            verify(http, times(4)).post(calls.capture());
            var paths = calls.getAllValues().stream().map(NacosInvokeDto::getPath).toList();
            assertEquals(List.of("/gateway/v2/sauth/login", "/sauth/remote/identity",
                    "/sauth/remote/identity", "/gateway/v2/sauth/logout"), paths);
        }
    }

    /**
     * 认证被拒绝时不得继续加载用户或签发本地会话。令牌为空或含额外 Cookie 时禁止发起查询。
     */
    @Test
    void rejectsInvalidCredentialsWithoutCallingSessionApis() {
        var context = mock(Easy4jContext.class);
        var http = mock(Easy4jNacosInvokerApi.class);
        when(context.get(Easy4jNacosInvokerApi.class)).thenReturn(http);
        var client = new NacosSauthRpc(context);
        try (var messages = mockStatic(I18nUtils.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            when(http.post(any())).thenReturn("""
                    {"code":"A00033","data":null}
                    """);
            assertEquals("A00033", client.login("lin", "wrong", null, null, null, null).getErrorCode());
            assertEquals("A00035", client.verify(null, false).getErrorCode());
            assertThrows(EasyException.class, () -> client.verify("bad; other=value", false));
            verify(http).post(argThat(call -> "/sauth/login".equals(call.getPath())));
            verifyNoMoreInteractions(http);
        }
    }

    /**
     * 身份快照只能来自当前请求已核验的本地会话，不能包含账号凭据或外部权限附加数据。
     */
    @Test
    void returnsOnlyVerifiedSessionFields() {
        var controller = new SAuthController();
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        assertThrows(EasyException.class, () -> controller.remoteIdentity(request, response, null));
        var user = SecurityUser.of(42L, "lin", "测试");
        user.setPassword("private-password");
        user.setPwdSalt("private-salt");
        var online = new OnlineUserInfo(user);
        request.setAttribute(OnlineUserInfo.class.getName(), online);
        assertThrows(EasyException.class, () -> controller.remoteIdentity(request, response, null));
        var session = new SecuritySession();
        session.setRealToken("private-signature");
        session.setShaTokenSalt("private-session-salt");
        session.setShaToken(session.genShaToken());
        session.setExpireTimeSeconds(4102444800000L);
        online.setSession(session);
        var item = new SecurityAuthority();
        item.setEnabled(true);
        item.setAuthorityCode("order:read");
        item.setExtMap(Map.of("sensitive", "private-extra"));
        online.setAuthorityList(Set.of(item, new SecurityAuthority()));
        try (var messages = mockStatic(I18nUtils.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            var snapshot = controller.remoteIdentity(request, response, null).getData();
            assertEquals("no-store", response.getHeader(HttpHeaders.CACHE_CONTROL));
            assertEquals(session.getShaToken(), snapshot.getToken());
            assertEquals(1, snapshot.getAuthorities().size());
            assertNull(snapshot.getAuthorities().get(0).getExtMap());
            assertFalse(JacksonUtil.toJson(snapshot).contains("private-"));
        }
    }
}
