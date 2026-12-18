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
package io.github.lbkones.sauthadmin;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.i18n.I18nUtils;
import org.mockito.Mockito;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.sauthadmin.AccessManagement.Command;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import io.github.lbkones.sauth.rbac.RbacTables;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.controller.RbacController;
import io.github.lbkones.sauth.controller.IdentityController;
import io.github.lbkones.sauth.controller.RbacIdentity;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import org.springframework.mock.web.MockHttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 用真实 ORM 和本地事务验证管理端批量授权、跨租户检查和审计的一致性。
 */
class SauthManagementTest {
    /**
     * 先分配有效角色，随后故意提交未知角色，验证删除的旧关系恢复且失败命令没有写入审计。
     */
    @Test
    void rollsBackInvalidGrantsAndSeparatesTenants() {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            var models = new ArrayList<Class<?>>(List.of(SecurityUser.class, SecuritySession.class));
            models.addAll(List.of(RbacTables.models()));
            for (Class<?> model : models) {
                try (var ddl = new DynamicDDL(db, null, model)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(true).setPrintSqlIs(false));
            var service = new AccessManagement(orm, new TransactionTemplate(new DataSourceTransactionManager(db)),
                    new PwdEncryptionService(), true, true);
            assertNull(service.snapshot(null).tenantId());
            var input = new Command();
            input.setDisplayName("测试");
            input.setActive(1);
            input.setAction("createTenant");
            input.setTenantId(2L);
            service.execute(input, "test");
            input.setTenantId(1L);
            service.execute(input, "test");
            input.setAction("createUser");
            input.setUsername("worker");
            input.setPassword("password-for-test");
            service.execute(input, "test");
            /*
             * 同一账号可加入其他租户，已加入的租户不再显示，非法租户不能获取全局账号列表。
             */
            assertTrue(service.joinableAccounts(1L).isEmpty());
            var candidates = service.joinableAccounts(2L);
            assertEquals(1, candidates.size());
            assertEquals("worker", candidates.get(0).getUsername());
            assertEquals("测试", candidates.get(0).getUsernameCn());
            assertThrows(EasyException.class, () -> service.joinableAccounts(3L));
            input.setAction("saveRole");
            input.setCode("user");
            service.execute(input, "test");
            input.setUserId(service.snapshot(1L).members().get(0).getUserId());
            input.setAction("assignRoles");
            input.setGrants(Set.of("user"));
            service.execute(input, "test");
            input.setGrants(Set.of("unknown"));
            assertThrows(EasyException.class, () -> service.execute(input, "test"));
            var snapshot = service.snapshot(1L);
            assertEquals("user", snapshot.userRoles().get(0).getRoleCode());
            assertEquals(4, snapshot.audit().size());
            /*
             * 默认排序同号时取编号小的租户。成员调序不得删除角色，角色改名不能重置原排序。
             */
            assertEquals(1L, service.snapshot(null).tenantId());
            input.setAction("sortMember");
            input.setSortOrder(-10);
            service.execute(input, "test");
            assertEquals(-10, service.snapshot(1L).members().get(0).getSortOrder());
            assertEquals(1, service.snapshot(1L).userRoles().size());
            input.setAction("saveRole");
            input.setCode("visitor");
            input.setActive(null);
            service.execute(input, "test");
            input.setSortOrder(null);
            input.setDisplayName("访客");
            service.execute(input, "test");
            var first = service.snapshot(1L).roles().get(0);
            assertEquals("visitor", first.getRoleCode());
            assertEquals("访客", first.getDisplayName());
            assertEquals(-10, first.getSortOrder());
            assertEquals(1, first.getActive());
            input.setAction("savePermission");
            service.execute(input, "test");
            var resource = service.snapshot(1L).permissions().get(0);
            assertEquals("api", resource.getResourceType());
            assertEquals(0, resource.getSortOrder());
            input.setSortOrder(100);
            service.execute(input, "test");
            var updated = service.snapshot(1L).permissions().get(0);
            assertEquals(resource.getPermissionId(), updated.getPermissionId());
            assertEquals(100, updated.getSortOrder());
            input.setAction("removeMember");
            input.setTenantId(2L);
            assertThrows(EasyException.class, () -> service.execute(input, "test"));
            assertTrue(service.snapshot(2L).members().isEmpty());
            input.setTenantId(1L);
            service.execute(input, "test");
            assertTrue(service.snapshot(1L).userRoles().isEmpty());
            assertTrue(service.snapshot(1L).members().isEmpty());
            assertEquals("worker", service.joinableAccounts(1L).get(0).getUsername());
            input.setAction("join");
            service.execute(input, "test");
            assertTrue(service.joinableAccounts(1L).isEmpty());
        } finally {
            db.shutdown();
        }
    }

    /**
     * 在两个租户间验证企业目录、批次回滚、组织停用以及应用关联的双向更新。
     */
    @Test
    void protectsTenantDirectory() {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try (var messages = Mockito.mockStatic(I18nUtils.class)) {
            messages.when(I18nUtils::getOperateSuccessStr).thenReturn("操作成功");
            var models = new ArrayList<Class<?>>(List.of(SecurityUser.class, SecuritySession.class));
            models.addAll(List.of(RbacTables.models()));
            for (Class<?> model : models) {
                try (var ddl = new DynamicDDL(db, null, model)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(true).setPrintSqlIs(false));
            var service = new AccessManagement(orm, new TransactionTemplate(new DataSourceTransactionManager(db)),
                    new PwdEncryptionService(), true, true);
            var rbac = new RbacService(orm);
            var c = new Command();
            c.setAction("createTenant");
            c.setDisplayName("测试");
            for (long tenant : List.of(2L, 1L)) {
                c.setTenantId(tenant);
                service.execute(c, "test");
            }
            c.setAction("saveOrganization");
            c.setCreditCode("91310000123456789A");
            c.setCode("hq");
            c.setExtraJson("{\"city\":\"上海\"}");
            service.execute(c, "test");
            assertEquals(c.getExtraJson(), service.snapshot(1L).directory().organizations().get(0).getExtraJson());
            assertTrue(service.snapshot(2L).directory().organizations().isEmpty());
            assertThrows(EasyException.class, () -> DirectoryAdmin.json("[]"));
            assertThrows(IllegalArgumentException.class, () -> DirectoryAdmin.json("{} {}"));
            c.setExtraJson(null);
            c.setTenantId(2L);
            c.setAction("saveDepartment");
            c.setOrgCode("hq");
            c.setCode("sales");
            assertThrows(EasyException.class, () -> service.execute(c, "test"));
            var batch = new Command();
            batch.setAction("batchOrganizations");
            batch.setTenantId(2L);
            var rows = new ArrayList<Command>();
            for (String suffix : List.of("B", "A")) {
                var row = new Command();
                row.setCode("org" + suffix);
                row.setCreditCode("91310000123456789" + suffix);
                row.setDisplayName("公司" + suffix);
                rows.add(row);
            }
            batch.setOrganizations(rows);
            assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> service.execute(batch, "test"));
            assertTrue(service.snapshot(2L).directory().organizations().isEmpty());
            rows.get(1).setCreditCode("91310000123456789C");
            service.execute(batch, "test");
            assertEquals(2, service.snapshot(2L).directory().organizations().size());
            rows.get(0).setDisplayName("更新机构");
            rows.get(0).setExtraJson("{\"labels\":[1,2]}");
            service.execute(batch, "test");
            var updated = service.snapshot(2L).directory().organizations().stream()
                    .filter(org -> "orgB".equals(org.getOrgCode())).findFirst().orElseThrow();
            assertEquals("更新机构", updated.getDisplayName());
            assertEquals(rows.get(0).getExtraJson(), updated.getExtraJson());

            c.setTenantId(1L);
            service.execute(c, "test");
            c.setCode("child");
            c.setParentCode("sales");
            service.execute(c, "test");
            c.setCode("sales");
            c.setParentCode("child");
            assertThrows(EasyException.class, () -> service.execute(c, "test"));
            c.setParentCode(null);
            c.setAction("createUser");
            c.setUsername("worker");
            c.setPassword("password-for-test");
            c.setDeptCode("child");
            service.execute(c, "test");
            var id = service.snapshot(1L).members().get(0).getUserId();
            c.setAction("deleteDepartment");
            assertThrows(EasyException.class, () -> service.execute(c, "test"));
            c.setAction("saveDepartment");
            c.setActive(0);
            service.execute(c, "test");
            assertThrows(EasyException.class, () -> rbac.resolveTenant(id, 1L));
            c.setActive(1);
            service.execute(c, "test");
            assertEquals(1L, rbac.resolveTenant(id, 1L));

            var api = new RbacController(orm, rbac);
            var user = SecurityUser.of(id, "worker", "测试");
            user.setTenantId(1L);
            var online = new OnlineUserInfo(user);
            online.setAuthorityList(Set.of());
            var request = new MockHttpServletRequest();
            request.setAttribute(OnlineUserInfo.class.getName(), online);
            assertEquals(2, api.profile(request).getData().departments().size());
            c.setAction("saveApplication");
            c.setCode("erp");
            service.execute(c, "test");
            c.setAction("linkTargets");
            c.setTargetType("department");
            c.setGrants(Set.of("sales"));
            service.execute(c, "test");
            assertEquals("erp", api.applications(request).getData().get(0).code());
            var identity = new IdentityController(Mockito.mock(SecurityService.class), new RbacIdentity(orm, rbac));
            var me = identity.me(request).getData();
            assertEquals(id, me.userId());
            assertEquals("测试", me.name());
            assertEquals("hq", me.organizations().get(0).code());
            assertEquals(2, me.departments().size());
            assertEquals(api.applications(request).getData(), me.applications());
            assertNull(me.token());
            /*
             * 编辑关联元数据后重提相同的授权，原记录的 JSON 不应被覆盖。
             */
            c.setAction("linkExtra");
            c.setTargetCode("sales");
            c.setExtraJson("{\"channel\":\"ops\"}");
            service.execute(c, "test");
            c.setAction("linkTargets");
            c.setExtraJson(null);
            service.execute(c, "test");
            assertEquals("{\"channel\":\"ops\"}", service.snapshot(1L).directory().appLinks().get(0).getExtraJson());
            assertFalse(api.check(request, "write", "erp").getData());
            c.setAction("linkApps");
            c.setCode("sales");
            c.setGrants(Set.of("missing"));
            assertThrows(EasyException.class, () -> service.execute(c, "test"));
            assertEquals(1, service.snapshot(1L).directory().appLinks().size());
            c.setGrants(Set.of());
            service.execute(c, "test");
            assertTrue(api.applications(request).getData().isEmpty());
            c.setAction("saveDictionary");
            c.setCode("state");
            service.execute(c, "test");
            c.setAction("saveDictItem");
            c.setDictCode("state");
            c.setCode("ready");
            c.setItemValue("1");
            service.execute(c, "test");
            assertEquals("1", api.dictionary(request, "state").getData().get(0).value());
            c.setAction("saveSetting");
            c.setCode("message");
            c.setValueType("text");
            c.setConfigValue("hello");
            service.execute(c, "test");
            assertThrows(EasyException.class, () -> api.setting(request, "message"));
            c.setPublished(1);
            service.execute(c, "test");
            assertEquals("hello", api.setting(request, "message").getData().value());
        } finally {
            db.shutdown();
        }
    }
    /**
     * 复现跨层拖动、同级排序、环路和失效锚点，确认另一个租户的同名菜单不受影响。
     */
    @Test
    void movesMenusWithinTenant() {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            for (Class<?> model : RbacTables.models()) {
                try (var ddl = new DynamicDDL(db, null, model)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            try (var ddl = new DynamicDDL(db, null, SecurityUser.class)) {
                ddl.autoDDLByJavaClass(true);
            }
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(true).setPrintSqlIs(false));
            var service = new AccessManagement(orm, new TransactionTemplate(new DataSourceTransactionManager(db)),
                    new PwdEncryptionService(), false, true);
            var command = new Command();
            command.setDisplayName("菜单");
            command.setResourceType("menu");
            for (long tenant : List.of(2L, 1L)) {
                command.setTenantId(tenant);
                command.setAction("createTenant");
                service.execute(command, "test");
                command.setAction("savePermission");
                for (String code : List.of("root", "a", "b")) {
                    command.setCode(code);
                    command.setParentCode("root".equals(code) ? null : "root");
                    service.execute(command, "test");
                }
            }
            command.setAction("moveMenu");
            command.setTargetCode("a");
            service.execute(command, "test");
            var reordered = service.snapshot(1L).permissions().stream()
                    .filter(p -> p.getParentCode() != null).toList();
            assertEquals(List.of("b", "a"), reordered.stream().map(RbacTables.Permission::getPermissionCode).toList());
            assertEquals(List.of(10, 20), reordered.stream().map(RbacTables.Permission::getSortOrder).toList());
            command.setTargetCode(null);
            command.setParentCode("a");
            service.execute(command, "test");
            assertEquals("a", service.snapshot(1L).permissions().stream()
                    .filter(p -> "b".equals(p.getPermissionCode())).findFirst().orElseThrow().getParentCode());
            assertEquals("root", service.snapshot(2L).permissions().stream()
                    .filter(p -> "b".equals(p.getPermissionCode())).findFirst().orElseThrow().getParentCode());
            command.setCode("root");
            command.setParentCode("b");
            assertThrows(EasyException.class, () -> service.execute(command, "test"));
            command.setParentCode(null);
            command.setTargetCode("missing");
            assertThrows(EasyException.class, () -> service.execute(command, "test"));
            command.setAction("deletePermission");
            assertThrows(EasyException.class, () -> service.execute(command, "test"));
            command.setAction("savePermission");
            command.setResourceType("api");
            assertThrows(EasyException.class, () -> service.execute(command, "test"));
        } finally {
            db.shutdown();
        }
    }
}
