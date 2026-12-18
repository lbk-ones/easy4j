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
package io.github.lbkones.sauth.controller;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.common.i18n.I18nUtils;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * 验证身份接口的统一返回类型，隔离认证服务，避免依赖真实会话存储。
 */
class SauthIdentityControllerTest {

    /**
     * 登录只在成功结果中下发一次令牌，查询当前身份和退出均不应再次暴露凭据。
     */
    @Test
    void wrapsIdentityAndLogoutInEasyResult() {
        var service = mock(SecurityService.class);
        var controller = new IdentityController(service);
        var user = SecurityUser.of(1L, "lin", "林");
        user.setTenantId(1001L);
        var session = new SecuritySession();
        session.setShaToken("test-token");
        var online = new OnlineUserInfo(session, user);
        online.setAuthorityList(Set.of());
        when(service.authentication(any(SecurityUser.class), isNull())).thenReturn(online);
        when(service.logout()).thenReturn(online).thenReturn(null);

        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        /*
         * 结果消息通常来自 Spring 国际化组件，此处仅替换消息来源，保留真实的结果构造逻辑。
         */
        try (var messages = mockStatic(I18nUtils.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            EasyResult<IdentityController.Identity> login = controller.login(
                    new IdentityController.Login("lin", "test-password", 1001L), request, response);
            assertTrue(login.isSuccess());
            assertEquals("no-store", response.getHeader("Cache-Control"));
            assertEquals("test-token", login.getData().token());
            assertEquals("lin", login.getData().username());

            assertThrows(EasyException.class, () -> controller.me(request));
            request.setAttribute(OnlineUserInfo.class.getName(), online);
            EasyResult<IdentityController.Identity> current = controller.me(request);
            assertTrue(current.isSuccess());
            assertEquals(1001L, current.getData().tenantId());
            assertNull(current.getData().token());

            EasyResult<Boolean> logout = controller.logout();
            assertTrue(logout.isSuccess());
            assertTrue(logout.getData());
            assertFalse(controller.logout().getData());
        }
    }
}
