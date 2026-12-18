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
package io.github.lbkones.sauth.domain;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.rbac.RbacTables;
import io.github.lbkones.sauth.rbac.RbacTables.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用独立内存库验证用户、会话和授权表的动态创建及跨租户隔离，测试结束释放数据库。
 */
class SecuritySessionTest {
    /**
     * 同名角色只允许读取本租户的授权，重复初始化保留数据和主键。
     */
    @Test
    void createsSchemaAndIsolatesTenantGrants() {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            var models = new ArrayList<Class<?>>(List.of(SecurityUser.class, SecuritySession.class));
            models.addAll(List.of(RbacTables.models()));
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(false));
            for (Class<?> model : models) {
                try (var ddl = new DynamicDDL(db, null, model)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            var user = SecurityUser.of(null, "sample", "测试账号");
            orm.save(user, SecurityUser.class);
            Long id = orm.queryOne("select * from sys_sec_user where username = ?", SecurityUser.class, "sample").getUserId();
            assertNotNull(id);
            for (long tenantId : List.of(1L, 2L)) {
                var tenant = new Tenant();
                tenant.setTenantId(tenantId);
                tenant.setDisplayName("租户" + tenantId);
                tenant.setActive(1);
                orm.save(tenant, Tenant.class);
                var member = new Member();
                member.setTenantId(tenantId);
                member.setUserId(id);
                member.setActive(1);
                orm.save(member, Member.class);
                var role = new Role();
                role.setTenantId(tenantId);
                role.setRoleCode("manager");
                role.setDisplayName("管理");
                role.setActive(1);
                orm.save(role, Role.class);

                /*
                 * 两个租户使用相同角色和权限编码，资源名称不同，验证联表查询没有串租户。
                 */
                var permission = new Permission();
                permission.setTenantId(tenantId);
                permission.setPermissionCode("read." + "x".repeat(123));
                permission.setDisplayName("资源".repeat(127) + tenantId);
                permission.setGroupCode("g".repeat(128));
                permission.setResourcePath("/" + "p".repeat(2047));
                permission.setResourceType("api");
                permission.setActive(1);
                orm.save(permission, Permission.class);
                var grant = new RolePermission();
                grant.setTenantId(tenantId);
                grant.setRoleCode(role.getRoleCode());
                grant.setPermissionCode(permission.getPermissionCode());
                orm.save(grant, RolePermission.class);
            }
            var assignment = new UserRole();
            assignment.setTenantId(1L);
            assignment.setUserId(id);
            assignment.setRoleCode("manager");
            orm.save(assignment, UserRole.class);
            for (Class<?> model : models) {
                try (var ddl = new DynamicDDL(db, null, model)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            /*
             * 重复授权使用新对象，确保失败来自业务唯一索引，而不是复用了第一次生成的主键。
             */
            var duplicate = new UserRole();
            duplicate.setTenantId(1L);
            duplicate.setUserId(id);
            duplicate.setRoleCode("manager");
            assertThrows(DuplicateKeyException.class, () -> orm.save(duplicate, UserRole.class));
            var service = new RbacService(orm);
            assertThrows(EasyException.class, () -> service.resolveTenant(id, null));
            assertThrows(EasyException.class, () -> service.resolveTenant(id, 3L));
            var authorities = service.authorities(id, 1L);
            assertEquals(2, authorities.size());
            assertEquals("manager", authorities.iterator().next().getRoleCode());
            var resource = authorities.stream().filter(grant -> grant.getAuthorityCode() != null)
                    .findFirst().orElseThrow();
            assertEquals("资源".repeat(127) + 1, resource.getAuthorityName());
            assertEquals(2048, resource.getPath().length());
            assertEquals(128, resource.getGroup().length());
            assertTrue(service.authorities(id, 2L).isEmpty());
        } finally {
            db.shutdown();
        }
    }

    /**
     * 用实际数据库元数据检查单列主键、唯一索引及默认值，避免只验证实体初始值。
     */
    @Test
    void createsSingleKeysUniqueIndexesAndDefaults() {
        var db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            var models = new ArrayList<Class<?>>(List.of(SecurityUser.class, SecuritySession.class));
            models.addAll(List.of(RbacTables.models()));
            var orm = OrmFactory.getInternal(db, config -> config.setInTransaction(false));
            for (Class<?> model : models) {
                try (var ddl = new DynamicDDL(db, null, model)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            var primaryKeys = orm.queryMapListBySql("""
                    select table_name from information_schema.index_columns
                    where table_schema = 'PUBLIC' and index_name in (
                        select index_name from information_schema.indexes where index_type_name = 'PRIMARY KEY'
                    )
                    group by table_name having count(*) = 1
                    """, false);
            assertEquals(16, primaryKeys.size());
            /*
             * 两张认证表独立于可选 RBAC。其余所有表都要有租户边界和真正的 H2 JSON 列。
             */
            assertEquals(RbacTables.models().length, orm.queryMapListBySql("""
                    select table_name from information_schema.columns
                    where table_schema = 'PUBLIC' and
                      ((column_name = 'TENANT_ID' and is_nullable = 'NO')
                      or (column_name = 'EXTRA_JSON' and data_type = 'JSON'))
                    group by table_name having count(*) = 2
                    """, false).size());
            var uniqueKeys = orm.queryMapListBySql("""
                    select index_name from information_schema.index_columns
                    where table_schema = 'PUBLIC' and is_unique = true
                    group by index_name having count(*) > 1
                    """, false);
            assertEquals(12, uniqueKeys.size());
            var defaults = orm.queryMapListBySql("""
                    select table_name, column_name from information_schema.columns
                    where table_schema = 'PUBLIC' and is_nullable = 'NO' and (
                        (column_name in ('SORT_ORDER', 'PWD_ERROR_COUNT', 'IS_DELETED', 'IS_INVALID')
                            and column_default = '0')
                        or (column_name = 'ACTIVE' and column_default = '1')
                        or (column_name = 'RESOURCE_TYPE' and column_default = '''api''')
                    )
                    """, false);
            assertEquals(24, defaults.size());
        } finally {
            db.shutdown();
        }
    }

    /**
     * 所有授权实体列均需提供建表注释，避免新增字段漏写。
     */
    @Test
    void documentsEveryRbacColumn() {
        for (var model : RbacTables.models()) {
            for (var field : model.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                var column = field.getAnnotation(DDLField.class);
                assertNotNull(column, field.toString());
                assertTrue(StrUtil.isNotBlank(column.comment()), field.toString());
            }
        }
    }
}
