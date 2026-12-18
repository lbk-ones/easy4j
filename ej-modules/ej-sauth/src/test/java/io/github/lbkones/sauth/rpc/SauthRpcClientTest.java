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
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.rpc.Easy4jRpcClient;
import io.github.lbkones.context.api.rpc.RpcPayloadTypes;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.pure.system.ServiceLoaderUtil;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 校验客户端只通过上下文取得认证代理，使用服务端核验的租户和权限。
 */
class SauthRpcClientTest {

    /**
     * 登录后执行回调，检查权限快照和失败码。对同一客户端重复调用应复用一个代理。
     */
    @Test
    void consumesVerifiedIdentityAndRejectsExpiredSession() {
        var context = mock(Easy4jContext.class);
        var client = mock(Easy4jRpcClient.class);
        var endpoint = mock(SauthRpc.class);
        var sessions = mock(SecurityContext.class);
        var service = new RpcSecurityService(context, sessions, "identity");
        when(context.get(Easy4jRpcClient.class)).thenReturn(client);
        when(client.reference("identity", SauthRpc.class)).thenReturn(endpoint);
        var request = new SecurityUser();
        request.setUsername("lin");
        request.setPassword("test");
        var result = new SauthRpc.Identity();
        result.setUsername("lin");
        result.setToken("test-token");
        result.setTenantId(17L);
        result.setExpiresAt(Long.MAX_VALUE);
        var role = new SecurityAuthority();
        role.setEnabled(true);
        role.setRoleCode("staff");
        result.setAuthorities(List.of(role));
        when(endpoint.login("lin", "test", null, null, null, null)).thenReturn(result);
        try (var framework = mockStatic(Easy4j.class)) {
            framework.when(Easy4j::getContext).thenReturn(context);
            var online = service.authentication(request, ctx -> assertEquals(17L, ctx.getDbUser().getTenantId()));
            assertEquals(List.of("staff"), online.getUser().getRoleCodeList());
            assertNull(online.getUser().getPassword());
            assertNull(online.getSession().getRealToken());
            assertNull(online.getSession().getShaTokenSalt());
            assertTrue(online.getSession().isValid());
            result.setExpiresAt(0L);
            assertThrows(EasyException.class, () -> service.authentication(request, null));
            result.setErrorCode("A00033");
            var denied = assertThrows(EasyException.class, () -> service.authentication(request, null));
            assertEquals("A00033", denied.getCode());
            verify(client).reference("identity", SauthRpc.class);
            verify(sessions).setSession(online.getSession());
        }
    }

    /**
     * 无需扫描应用目录就能发现契约类型，用户和会话表实体不得注册为传输类型。
     */
    @Test
    void declaresOnlyContractPayloads() {
        var types = ServiceLoaderUtil.loadList(RpcPayloadTypes.class).stream()
                .filter(SauthRpcPayloadTypes.class::isInstance).findFirst().orElseThrow().types();
        assertEquals(Set.of(SauthRpc.Identity.class, SecurityAuthority.class), types);
        assertFalse(types.contains(SecuritySession.class));
        assertFalse(types.contains(SecurityUser.class));
    }
}
