package io.github.lbkones.sauthadmin;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.context.Config;
import io.github.lbkones.context.api.storage.FileStorage;
import io.github.lbkones.context.api.storage.StoredFile;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauthadmin.AccessManagement.Command;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import io.github.lbkones.sauth.oauth.OAuthClients;
import io.github.lbkones.sauth.rbac.RbacTables;
import io.github.lbkones.sauth.rbac.RbacTables.Application;
import io.github.lbkones.pure.time.SystemClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.env.MockPropertySource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 从控制台管理入口验证应用密钥、文件补偿以及多租户用户筛选。每例使用独立内存库。
 */
class SauthAdminApiTest {
    private EmbeddedDatabase db;
    private IDBAccess orm;
    private TransactionTemplate tx;
    private AccessManagement service;
    private FileStorage files;

    /**
     * 建立两个租户和可检查上传与删除次数的上下文文件服务。
     */
    @BeforeEach
    void setup() {
        db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        var models = new ArrayList<Class<?>>(List.of(SecurityUser.class, SecuritySession.class));
        models.addAll(List.of(RbacTables.models()));
        for (var model : models) {
            try (var ddl = new DynamicDDL(db, null, model)) {
                ddl.autoDDLByJavaClass(true);
            }
        }
        orm = OrmFactory.getInternal(db, config -> config.setInTransaction(true).setPrintSqlIs(false));
        tx = new TransactionTemplate(new DataSourceTransactionManager(db));
        var context = new Config().easy4jContext();
        files = mock(FileStorage.class);
        context.register(files);
        service = new AccessManagement(orm, tx, new PwdEncryptionService(), true, true, context);
        for (long tenant : List.of(1L, 2L)) {
            var input = new Command();
            input.setAction("createTenant");
            input.setTenantId(tenant);
            input.setDisplayName("部门" + tenant);
            service.execute(input, "test");
        }
    }

    /**
     * 销毁当前测试的临时数据库。
     */
    @AfterEach
    void close() {
        db.shutdown();
    }

    /**
     * 复用同一应用表单，复现重复登记、普通编辑和密钥轮换，检查审计和目录脱敏。
     */
    @Test
    void issuesClientSecretOnlyOnce() {
        var c = application();
        c.setRedirectUri("http://client.example/callback");
        assertThrows(EasyException.class, () -> service.execute(c, "test"));
        c.setRedirectUri("https://client.example/callback?%63ode=1");
        assertThrows(EasyException.class, () -> service.execute(c, "test"));
        c.setRedirectUri("https://client.example/callback");
        c.setAllowedScopes("profile  read profile");
        var credentials = service.executeWithResult(c, "test");
        assertThrows(EasyException.class, () -> service.execute(c, "test"));
        var app = orm.queryOne(WhereBuild.get().eq("tenant_id", 1), Application.class);
        String secret = (String) credentials.get("clientSecret");
        assertEquals(credentials.get("clientId"), app.getClientId());
        assertTrue(OAuthClients.matches(app, secret));
        assertEquals("profile read", app.getAllowedScopes());
        assertFalse(JacksonUtil.toJson(app).contains(app.getClientSecretHash()));
        assertFalse(app.toString().contains(app.getClientSecretHash()));
        c.setCreateOnly(false);
        c.setRedirectUri(null);
        c.setAllowedScopes(null);
        assertFalse(service.executeWithResult(c, "test").containsKey("clientSecret"));
        c.setAction("rotateAppSecret");
        var rotated = service.executeWithResult(c, "test");
        assertEquals(credentials.get("clientId"), rotated.get("clientId"));
        var updated = orm.queryByPrimaryKey(app.getAppId(), Application.class);
        assertFalse(OAuthClients.matches(updated, secret));
        assertTrue(OAuthClients.matches(updated, (String) rotated.get("clientSecret")));
        assertEquals(app.getRedirectUri(), updated.getRedirectUri());
        var snapshot = service.snapshot(1L);
        assertNull(snapshot.directory().applications().get(0).getClientSecretHash());
        assertFalse(JacksonUtil.toJson(snapshot).contains(secret));
    }

    /**
     * 使用真实图片校验，模拟外层事务回滚和删除，确保旧文件与新文件的清理时机正确。
     *
     * @throws IOException 无法准备或处理内存图片
     */
    @Test
    void bindsOnlyVerifiedUploads() throws IOException {
        var app = application();
        service.execute(app, "test");
        assertThrows(EasyException.class, () -> service.uploadIcon(1L, "erp", new byte[]{1}, "test"));
        assertThrows(EasyException.class, () -> service.uploadIcon(2L, "erp", new byte[]{1}, "test"));
        assertThrows(EasyException.class, () -> service.uploadIcon(1L, "erp", png(1025), "test"));
        verifyNoInteractions(files);
        String first = "a".repeat(32);
        String next = "b".repeat(32);
        when(files.upload(isNull(), anyString(), eq("image/png"), any(), anyLong(), eq(FileStorage.Visibility.PUBLIC)))
                .thenReturn(icon(first), icon(next));
        byte[] png = png(8);
        assertEquals(icon(first).url(), service.uploadIcon(1L, "erp", png, "test").get("iconUrl"));
        tx.executeWithoutResult(status -> {
            assertDoesNotThrow(() -> service.uploadIcon(1L, "erp", png, "test"));
            status.setRollbackOnly();
        });
        verify(files).delete(next);
        verify(files, never()).delete(first);
        assertEquals(icon(first).url(), service.snapshot(1L).directory().applications().get(0).getIconUrl());
        app.setAction("deleteApplication");
        service.execute(app, "test");
        verify(files).delete(first);
    }

    /**
     * 使用同一全局账号加入两个租户，仅一个租户有角色，验证关联筛选与详情都限定到请求租户。
     */
    @Test
    void isolatesMemberFiltersAndRestrictsCommands() {
        var c = new Command();
        c.setTenantId(1L);
        c.setUsername("worker");
        c.setPassword("password-for-test");
        c.setDisplayName("业务人员");
        c.setStaffNo("S101");
        c.setAction("createUser");
        service.execute(c, "test");
        c.setTenantId(2L);
        c.setAction("join");
        service.execute(c, "test");
        c.setTenantId(1L);
        c.setCode("sales");
        c.setAction("saveRole");
        service.execute(c, "test");
        c.setUserId(service.snapshot(1L).members().get(0).getUserId());
        var controller = new SauthConsoleController();
        try (var app = new GenericApplicationContext()) {
            app.setEnvironment(new MockEnvironment().withProperty("easy4j.console.username", "operator"));
            app.getBeanFactory().registerSingleton("accessManagement", service);
            app.refresh();
            try (var ignored = Easy4j.useApplicationContext(app)) {
                var response = new MockHttpServletResponse();
                var grant = request(Map.of("tenantId", 1, "userId", c.getUserId(),
                        "action", "assignRoles", "grants", Set.of("sales")));
                controller.grants(grant, response);
                assertEquals(200, response.getStatus());
                for (int tenant : List.of(1, 2)) {
                    var request = request(Map.of("tenantId", tenant, "roleCode", "sales", "keyword", "S10",
                            "displayName", "业务", "active", 1, "pageSize", 1));
                    var page = assertInstanceOf(PageRes.class, controller.users(request, response));
                    assertEquals(tenant == 1 ? 1 : 0, page.getTotal());
                    var detail = assertInstanceOf(AdminUsers.Detail.class,
                            controller.detail(request(Map.of("tenantId", tenant, "staffNo", "S101")), response));
                    assertEquals(tenant == 1 ? List.of("sales") : List.of(), detail.roles());
                    assertEquals(tenant, detail.user().getTenantId());
                    assertFalse(JacksonUtil.toJson(detail).contains("pwdSalt"));
                }
                controller.grants(request(Map.of("action", "deleteRole", "code", "sales", "tenantId", 1)), response);
                assertEquals(400, response.getStatus());
                var crossSite = request(Map.of("tenantId", 1));
                crossSite.addHeader("Sec-Fetch-Site", "cross-site");
                controller.users(crossSite, response);
                assertEquals(403, response.getStatus());
            }
        }
    }

    /**
     * 在没有成员关系的账号上通过 HTTP 管理入口验证脱敏、查询、编辑和全局审计的隔离。
     * 不允许把租户命令、用户表内部属性或跨站写请求交给用户池。
     * 审计使用写入时的操作人，普通查询不读取控制台账号。
     */
    @Test
    void managesGlobalAccountsWithoutCreatingMembers() {
        var controller = new SauthConsoleController();
        try (var app = new GenericApplicationContext()) {
            app.setEnvironment(new MockEnvironment().withProperty("easy4j.console.username", "operator")
                    .withProperty("easy4j.sauth.oauth2.server-enabled", "true")
                    .withProperty("easy4j.sauth.oauth2.login.password-template", "strong"));
            app.getBeanFactory().registerSingleton("accessManagement", service);
            app.refresh();
            try (var ignored = Easy4j.useApplicationContext(app)) {
                var response = new MockHttpServletResponse();
                var input = Map.of("action", "create", "username", "reader", "displayName", "读者",
                        "password", "Reader-pass-2026", "email", "Reader@example.org", "phone", "13900001234",
                        "idCard", "98765432109876543x", "mapCode", "example-user-01");
                var receipt = assertInstanceOf(Map.class, controller.poolChange(request(input), response));
                assertEquals(200, response.getStatus(), receipt.toString());
                String id = (String) receipt.get("userId");
                assertNotNull(id);
                /*
                 * 模拟控制台账号在创建和编辑之间更新。额外的端口配置用于发现整棵配置的重复绑定。
                 */
                var changed = spy(new MockPropertySource("operator-change")
                        .withProperty("easy4j.console.username", "auditor")
                        .withProperty("easy4j.server-port", "8080"));
                app.getEnvironment().getPropertySources().addFirst(changed);
                var page = assertInstanceOf(PageRes.class, controller.pool(request(Map.of(
                        "keyword", "READER@", "enabled", true, "pageSize", 1)), response));
                assertEquals(1, page.getTotal());
                verify(changed, never()).getProperty("easy4j.console.username");
                var json = JacksonUtil.toJson(page);
                for (String secret : List.of("Reader-pass-2026", "reader@example.org", "13900001234",
                        "98765432109876543", "example-user-01", "pwdSalt", "password")) {
                    assertFalse(json.contains(secret));
                }
                assertTrue(json.contains("••••1234"));
                assertTrue(service.snapshot(1L).members().isEmpty());
                assertEquals(1, service.joinableAccounts(1L).size());
                /*
                 * 可选资料既能清空也能保留，编辑姓名不得覆盖密码、修改时间或账号启停状态。
                 */
                controller.poolChange(request(Map.of("action", "edit", "userId", id,
                        "displayName", "新姓名", "email", "", "phone", "13800000001")), response);
                assertEquals(200, response.getStatus());
                var user = orm.queryByPrimaryKey(Long.valueOf(id), SecurityUser.class);
                assertEquals("新姓名", user.getUsernameCn());
                assertEquals("13800000001", user.getPhone());
                assertNull(user.getEmail());
                assertEquals("98765432109876543X", user.getIdCard());
                assertNotNull(user.getPwdChangedAt());
                assertTrue(user.isEnabled());
                List<?> logs = assertInstanceOf(List.class, controller.poolAudit(request(Map.of("userId", id)), response));
                assertEquals(2, logs.size());
                assertEquals(Set.of("operator", "auditor"), logs.stream().map(RbacTables.Audit.class::cast)
                        .map(RbacTables.Audit::getOperatorName).collect(Collectors.toSet()));
                verify(changed, never()).getProperty("easy4j.server-port");
                assertFalse(JacksonUtil.toJson(logs).contains(user.getPhone()));
                assertEquals(1, service.snapshot(1L).audit().size());
                for (var invalid : List.of(Map.of("action", "create", "username", "bad", "displayName", "弱密码",
                                "password", "all-lowercase-password"),
                        Map.of("action", "edit", "userId", id, "tenantId", 1),
                        Map.of("action", "disable", "userId", id, "isEnabled", true),
                        Map.of("action", "edit", "userId", id, "password", "NoMixedChange-2026"),
                        Map.of("action", "enable", "userId", id, "email", "other@example.org"),
                        Map.of("action", "resetPassword", "userId", id, "password", "short"),
                        Map.of("action", "create", "username", user.getPhone(), "displayName", "别名冲突",
                                "password", "Another-pass-2026"))) {
                    var rejected = new MockHttpServletResponse();
                    controller.poolChange(request(invalid), rejected);
                    assertEquals(400, rejected.getStatus());
                }
                var crossSite = request(Map.of("action", "delete", "userId", id));
                crossSite.addHeader("Sec-Fetch-Site", "cross-site");
                controller.poolChange(crossSite, response);
                assertEquals(403, response.getStatus());
                assertEquals(2, service.pool().history(new UserPool.History(null)).size());
                var deleted = new MockHttpServletResponse();
                controller.poolChange(request(Map.of("action", "delete", "userId", id)), deleted);
                assertEquals(200, deleted.getStatus());
                assertTrue(service.joinableAccounts(1L).isEmpty());
                assertEquals(0, service.pool().list(new UserPool.Query()).getTotal());
                assertEquals(3, service.pool().history(new UserPool.History(null)).size());
            }
        }
    }

    /**
     * 同一账号加入两个租户后，任何成员关系都禁止删除。停用与重置均跨租户撤销数据库会话，
     * 密码修改和管理员解锁清除连续失败及临时锁定，累计次数保持不变。
     */
    @Test
    void protectsSharedAccountsAndResetsTemporaryLocks() {
        var c = new Command();
        c.setAction("createUser");
        c.setTenantId(1L);
        c.setUsername("shared");
        c.setPassword("Shared-pass-2026");
        c.setDisplayName("共享");
        service.execute(c, "operator");
        c.setAction("join");
        c.setTenantId(2L);
        service.execute(c, "operator");
        Long id = service.snapshot(1L).members().get(0).getUserId();
        var pool = service.pool();
        var first = pool.list(new UserPool.Query()).getRecords(UserPool.User.class).get(0);
        assertEquals(List.of("1", "2"), first.tenantIds());
        var change = new UserPool.Change();
        change.setUserId(id);
        change.setAction("delete");
        assertThrows(EasyException.class, () -> pool.change(change, "operator"));
        assertTrue(pool.history(new UserPool.History(id)).isEmpty());
        for (String action : List.of("disable", "resetPassword")) {
            for (long tenant : List.of(1L, 2L)) {
                var session = new SecuritySession();
                session.setUserId(id);
                session.setTenantId(tenant);
                session.setRealToken("test" + tenant);
                session.setShaToken("test" + tenant);
                orm.save(session, SecuritySession.class);
            }
            orm.update(new UpdateBuild().set(true, "pwd_locked_until", new Date(SystemClock.now() + 60_000))
                    .set(true, "pwd_failure_total", 7L).set(true, "pwd_error_count", 3)
                    .eq("user_id", id), SecurityUser.class);
            change.setAction(action);
            if (action.equals("resetPassword")) change.setPassword("Changed-pass-2026");
            pool.change(change, "operator");
            assertFalse(orm.exists(WhereBuild.get().eq("user_id", id), SecuritySession.class));
            if (action.equals("disable")) {
                var disabled = new UserPool.Query();
                disabled.setEnabled(false);
                assertEquals(1, pool.list(disabled).getTotal());
                assertEquals(1, service.snapshot(2L).members().get(0).getActive());
                change.setAction("enable");
                pool.change(change, "operator");
                change.setAction("unlock");
                pool.change(change, "operator");
            }
            var user = orm.queryByPrimaryKey(id, SecurityUser.class);
            assertTrue(user.isEnabled());
            assertNull(user.getPwdLockedUntil());
            assertEquals(0, user.getPwdErrorCount());
            assertEquals(7L, user.getPwdFailureTotal());
        }
        c.setAction("resetPassword");
        c.setUserId(id);
        c.setPassword("Changed-again-2026");
        service.execute(c, "operator");
        var user = orm.queryByPrimaryKey(id, SecurityUser.class);
        assertEquals(new PwdEncryptionService().encrypt(c.getPassword(), user), user.getPassword());
        assertNotNull(user.getPwdChangedAt());
    }

    /**
     * 构造带管理标记的 JSON 请求。
     *
     * @param data 本次提交的数据
     * @return 单次使用的请求
     */
    private MockHttpServletRequest request(Map<String, ?> data) {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Sauth-Admin", "1");
        request.setContentType("application/json");
        request.setContent(JacksonUtil.toJson(data).getBytes(StandardCharsets.UTF_8));
        return request;
    }

    /**
     * 创建只允许新增的测试应用。
     *
     * @return 可被独立修改的管理指令
     */
    private Command application() {
        var c = new Command();
        c.setTenantId(1L);
        c.setAction("saveApplication");
        c.setCreateOnly(true);
        c.setCode("erp");
        c.setDisplayName("业务系统");
        return c;
    }

    /**
     * 构造一个透明图标用于测试解码前的边界校验。
     *
     * @param width 图片宽度，单位像素
     * @return PNG 字节
     * @throws IOException 编码失败
     */
    private byte[] png(int width) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, 1, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    /**
     * 生成与上下文接口一致的托管文件回执。
     *
     * @param id 文件标识
     * @return 公开图标记录
     */
    private StoredFile icon(String id) {
        return new StoredFile(id, "demo", "icon.png", "image/png", 1, "digest", 0, FileStorage.URL_PREFIX + id);
    }
}
