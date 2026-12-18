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
package easy4j.module.sauth.rpc;

import tools.jackson.core.type.TypeReference;
import easy4j.infra.common.i18n.I18nUtils;
import easy4j.infra.context.api.sca.Easy4jNacosInvokerApi;
import easy4j.module.sauth.context.SecurityContext;
import easy4j.module.sauth.core.NacosInvokerApi;
import easy4j.module.sauth.core.loadauthority.LoadAuthorityByRpcDefault;
import easy4j.module.sauth.core.loaduser.LoadUserByRpcDefault;
import easy4j.module.sauth.domain.SecurityAuthority;
import easy4j.module.sauth.domain.SecurityUser;
import easy4j.module.sauth.domain.SecuritySession;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 使用模拟的内部 HTTP 调用核对默认 Nacos 客户端的首次查询与请求缓存。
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
}
