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
package io.github.lbkones.sauth.authorization;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.sauth.annotations.HasPermission;
import io.github.lbkones.sauth.annotations.HasRole;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;

/**
 * 直接使用 MVC 方法元数据验证角色、权限和组的组合逻辑。
 */
class SauthAuthorizationTest {
    private final DefaultAuthorizationStrategy strategy = new DefaultAuthorizationStrategy();
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/orders");

    /**
     * 要求同时具备两个读取权限以及指定角色。
     */
    @HasRole("operator")
    @HasPermission(value = {"read", "export"}, and = true)
    public void exportOrders() {
    }

    /**
     * 具备指定组或权限之一即可读取。
     */
    @HasPermission(value = "read", group = "reports")
    public void readOrders() {
    }

    /**
     * 验证无权限、单项命中、禁用权限及角色缺失均拒绝，补齐后通过。
     *
     * @throws NoSuchMethodException 测试方法名与夹具不一致时抛出
     */
    @Test
    void requiresEveryCondition() throws NoSuchMethodException {
        var handler = new HandlerMethod(this, "exportOrders");
        var online = new OnlineUserInfo();
        online.setAuthorityList(Set.of());
        assertThrows(EasyException.class, () -> strategy.authorization(request, online, handler));
        var read = new SecurityAuthority();
        read.setEnabled(true);
        read.setAuthorityCode("read");
        read.setRoleCode("operator");
        var export = new SecurityAuthority();
        export.setAuthorityCode("export");
        online.setAuthorityList(Set.of(read, export));
        assertThrows(EasyException.class, () -> strategy.authorization(request, online, handler));
        export.setEnabled(true);
        assertDoesNotThrow(() -> strategy.authorization(request, online, handler));
        read.setRoleCode("visitor");
        assertThrows(EasyException.class, () -> strategy.authorization(request, online, handler));
    }

    /**
     * 角色编码兼作权限时，一次授权只读取一次租户开关。
     * 下一次请求开启租户模式后，同样的角色编码不能再作为权限放行。
     *
     * @throws NoSuchMethodException 测试方法名与夹具不一致时抛出
     */
    @Test
    void readsRoleFallbackOncePerAuthorization() throws NoSuchMethodException {
        var handler = new HandlerMethod(this, "exportOrders");
        var online = new OnlineUserInfo();
        var operator = new SecurityAuthority();
        operator.setEnabled(true);
        operator.setRoleCode("operator");
        var read = new SecurityAuthority();
        read.setEnabled(true);
        read.setRoleCode("read");
        var export = new SecurityAuthority();
        export.setEnabled(true);
        export.setRoleCode("export");
        online.setAuthorityList(Set.of(operator, read, export));
        var tenantMode = new SauthProperties();
        tenantMode.setRbacEnabled(true);
        try (var framework = mockStatic(Easy4j.class)) {
            framework.when(Easy4j::getSauthProperties).thenReturn(new SauthProperties(), tenantMode);
            assertDoesNotThrow(() -> strategy.authorization(request, online, handler));
            assertThrows(EasyException.class, () -> strategy.authorization(request, online, handler));
            framework.verify(Easy4j::getSauthProperties, times(2));
        }
    }

    /**
     * 只命中权限组时也允许通过默认的任一匹配规则。
     *
     * @throws NoSuchMethodException 测试方法名与夹具不一致时抛出
     */
    @Test
    void acceptsGroupWithoutCode() throws NoSuchMethodException {
        var handler = new HandlerMethod(this, "readOrders");
        var online = new OnlineUserInfo();
        var group = new SecurityAuthority();
        group.setGroup("reports");
        group.setEnabled(true);
        online.setAuthorityList(Set.of(group));
        assertDoesNotThrow(() -> strategy.authorization(request, online, handler));
    }
}
