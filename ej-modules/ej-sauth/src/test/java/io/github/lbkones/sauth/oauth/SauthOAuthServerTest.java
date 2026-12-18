package io.github.lbkones.sauth.oauth;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.rbac.RbacTables;
import io.github.lbkones.sauth.rbac.RbacTables.AppLink;
import io.github.lbkones.sauth.rbac.RbacTables.Application;
import io.github.lbkones.sauth.rbac.RbacTables.Member;
import io.github.lbkones.sauth.rbac.RbacTables.Tenant;
import io.github.lbkones.sauth.session.SessionStrategy;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.time.SystemClock;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 从 Servlet 入口覆盖工作台、授权码、内省、用户信息和撤销。独立 H2 使用真实事务和 DDL，
 * 仅替换本地账号认证和会话策略，避免测试依赖全局容器。
 */
class SauthOAuthServerTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CALLBACK = "https://orders.example/callback?client=orders";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private EmbeddedDatabase db;
    private IDBAccess orm;
    private SecuritySession session;
    private SessionStrategy sessions;
    private OAuthServlet servlet;
    private String clientId;
    private String basic;
    private String other;

    /**
     * 创建两个客户端，仅向当前成员授权第一个。使用 RFC 7636 示例值校验 S256 计算。
     */
    @BeforeEach
    void setup() {
        db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        var models = new ArrayList<>(List.<Class<?>>of(SecurityUser.class, OAuthGrant.class));
        models.addAll(List.of(RbacTables.models()));
        for (var model : models) {
            try (var ddl = new DynamicDDL(db, null, model)) {
                ddl.autoDDLByJavaClass(true);
            }
        }
        orm = OrmFactory.getInternal(db, config -> config.setInTransaction(false).setPrintSqlIs(false));
        var tenant = new Tenant();
        tenant.setTenantId(101L);
        tenant.setDisplayName("演示租户");
        orm.save(tenant, Tenant.class);
        var user = SecurityUser.of(null, "test", "演示成员");
        orm.save(user, SecurityUser.class);
        Long userId = orm.queryOne(WhereBuild.get().eq("username", "test"), SecurityUser.class).getUserId();
        var member = new Member();
        member.setUserId(userId);
        member.setTenantId(101L);
        orm.save(member, Member.class);
        basic = register("orders");
        other = register("books");
        clientId = orm.queryOne(WhereBuild.get().eq("app_code", "orders"), Application.class).getClientId();
        var link = new AppLink();
        link.setTenantId(101L);
        link.setAppCode("orders");
        link.setTargetType("member");
        link.setTargetCode(userId.toString());
        orm.save(link, AppLink.class);
        session = new SecuritySession();
        session.setUserId(userId);
        session.setShaTokenType(SecuritySession.PORTAL_TOKEN);
        session.setUsername("test");
        session.setTenantId(101L);
        session.setRealToken(OAuthClients.randomValue());
        session.setShaTokenSalt("salt");
        session.setShaToken(session.genShaToken());
        session.setExpireTimeSeconds(SystemClock.now() + 600_000);
        sessions = mock(SessionStrategy.class);
        when(sessions.getSession(session.getShaToken())).thenReturn(session);
        var service = mock(SecurityService.class);
        when(service.authentication(any(SecurityUser.class), isNull())).thenReturn(new OnlineUserInfo(session, user));
        servlet = new OAuthServlet(new OAuthServer(db, service, sessions, new SauthProperties.OAuth2()));
    }

    /**
     * 每例独立释放数据库和授权记录。
     */
    @AfterEach
    void close() {
        db.shutdown();
    }

    /**
     * 普通业务登录令牌即使被放入同名 Cookie，也不能跳过单点登录的独立挑战或注销业务会话。
     *
     * @throws IOException 模拟请求读写失败
     */
    @Test
    void ignoresBusinessSessionsInPortalCookies() throws IOException {
        session.setShaTokenType(null);
        assertEquals(401, get("/apps", null, true, null).getStatus());
        assertEquals(204, post("/logout", "", "browser").getStatus());
        verify(sessions, never()).deleteSession(anyString());
    }

    /**
     * 验证无会话时的登录页、上下文路径下的 Cookie、应用直达和退出。页面不包含任何密钥。
     *
     * @throws IOException 模拟请求读写失败
     */
    @Test
    void usesScopedCookieAndOnlyRegisteredTargets() throws IOException {
        var login = get("/authorize", query(), false, null);
        assertEquals(200, login.getStatus());
        assertTrue(login.getContentAsString().contains("data-tenant=\"101\""));
        var blocked = post("/login", "username=test&password=test", null);
        assertEquals(403, blocked.getStatus());
        var response = post("/login", "username=test&password=test&tenant_id=101", "browser");
        assertEquals(204, response.getStatus());
        Cookie cookie = response.getCookie("EJ_SSO");
        assertNotNull(cookie);
        assertEquals("/org/oauth2", cookie.getPath());
        assertTrue(cookie.isHttpOnly());
        assertTrue(cookie.getSecure());
        assertEquals("Lax", cookie.getAttribute("SameSite"));
        assertEquals("", response.getContentAsString());
        assertEquals("/org/oauth2/workbench", get("/login", null, true, null).getHeader("Location"));
        assertEquals("https://orders.example/start",
                get("/login", "app=orders&returnUrl=https://unknown.example", true, null).getHeader("Location"));
        assertEquals("https://orders.example/start",
                get("/launch", "client_id=" + clientId, true, null).getHeader("Location"));
        assertEquals(403, get("/launch", "app=books", true, null).getStatus());
        var apps = get("/apps", null, true, null);
        assertEquals(1, json(apps).path("applications").size());
        assertFalse(apps.getContentAsString().contains("clientSecret"));
        var logout = post("/logout", "", "browser");
        assertEquals(0, logout.getCookie("EJ_SSO").getMaxAge());
        verify(sessions).deleteSession(session.getShaToken());
    }

    /**
     * 回调必须精确匹配。未知查询、重复字段、明文 PKCE、未登记范围和错误的客户端认证不能取得令牌。
     *
     * @throws IOException 模拟请求读写失败
     */
    @Test
    void rejectsRedirectSubstitutionAndProofDowngrades() throws IOException {
        var bad = get("/authorize", query().replace("orders.example", "orders.example.attacker"), true, null);
        assertEquals(400, bad.getStatus());
        assertNull(bad.getHeader("Location"));
        assertEquals(400, get("/authorize", query() + "&%73tate=another", true, null).getStatus());
        assertTrue(get("/authorize", query().replace("S256", "plain"), true, null)
                .getHeader("Location").contains("error=invalid_request"));
        assertTrue(get("/authorize", query().replace("profile", "admin"), true, null)
                .getHeader("Location").contains("error=invalid_scope"));
        var denied = post("/introspect", "token=invalid", "Basic YmFk");
        assertEquals(401, denied.getStatus());
        assertTrue(denied.getHeader("WWW-Authenticate").startsWith("Basic"));
        String code = authorize();
        assertEquals(400, post("/token", tokenForm(code).replace(VERIFIER, "a".repeat(43)), basic).getStatus());
        assertEquals(400, post("/token", tokenForm(code), other).getStatus());
        assertEquals(400, post("/token", tokenForm(code).replace("orders.example", "other.example"), basic).getStatus());
        assertEquals(400, post("/token", tokenForm(code) + "&code=other", basic).getStatus());
        assertEquals(200, post("/token", tokenForm(code), basic).getStatus());
    }

    /**
     * 核对令牌格式、受众、会话上限和用户资料，跨应用、撤销或成员失权后只返回 inactive。
     *
     * @throws IOException 模拟请求读写失败
     */
    @Test
    void introspectsOnlyLiveGrantsForTheirAudience() throws IOException {
        String token = exchange();
        var claims = json(post("/introspect", "token=" + token, basic));
        assertTrue(claims.path("active").booleanValue());
        assertEquals(clientId, claims.path("aud").stringValue());
        assertEquals("101:" + session.getUserId(), claims.path("sub").stringValue());
        assertTrue(claims.path("exp").isNumber());
        assertTrue(claims.path("exp").asLong() <= session.getExpireTimeSeconds() / 1000L);
        var profile = json(get("/userinfo", null, false, "Bearer " + token));
        assertEquals("test", profile.path("username").stringValue());
        assertFalse(profile.has("permissions"));
        assertInactive(token, other);
        post("/revoke", "token=" + token, other);
        assertTrue(json(post("/introspect", "token=" + token, basic)).path("active").booleanValue());
        assertEquals(200, post("/revoke", "token=" + token, basic).getStatus());
        assertInactive(token, basic);
        assertEquals(401, get("/userinfo", null, false, "Bearer " + token).getStatus());
        String renewed = exchange();
        orm.delete(WhereBuild.get().eq("tenant_id", 101L), AppLink.class);
        assertInactive(renewed, basic);
    }

    /**
     * 验证令牌独立过期、密钥轮换和会话失效三条路径，数据库中不存储可直接使用的原始凭据。
     *
     * @throws IOException 模拟请求读写失败
     */
    @Test
    void rechecksExpirySecretAndSession() throws IOException {
        String expired = exchange();
        String hash = DigestUtil.sha256Hex(expired);
        OAuthGrant row = orm.queryByPrimaryKey(hash, OAuthGrant.class);
        assertNotEquals(session.getShaToken(), row.getSessionCipher());
        orm.update(new UpdateBuild().set(true, "expires_at", 1L).eq("grant_hash", hash), OAuthGrant.class);
        assertInactive(expired, basic);
        var previous = exchange();
        var app = orm.queryOne(WhereBuild.get().eq("client_id", clientId), Application.class);
        String next = OAuthClients.rotate(app);
        orm.update(app, false, WhereBuild.get().eq("client_id", clientId), Application.class);
        assertEquals(401, post("/introspect", "token=" + previous, basic).getStatus());
        basic = basic(clientId, next);
        assertInactive(previous, basic);
        var live = exchange();
        session.setIsInvalid(1);
        assertInactive(live, basic);
    }

    /**
     * 并发兑换相同授权码，只允许一个请求成功。已确认重放后撤销同一授权码签发的令牌。
     *
     * @throws Exception 请求执行、并发等待或资源回收失败
     */
    @Test
    void consumesCodeOnceAcrossConcurrentRequests() throws Exception {
        String form = tokenForm(authorize());
        var pool = Easy4jThreads.newFixedThreadPool(4, "sauth-exchange");
        var start = new CountDownLatch(1);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return post("/token", form, basic);
                }));
            }
            start.countDown();
            List<String> tokens = new ArrayList<>();
            for (var future : futures) {
                var response = future.get(10, TimeUnit.SECONDS);
                if (response.getStatus() == 200) tokens.add(json(response).path("access_token").stringValue());
                else assertEquals("invalid_grant", json(response).path("error").stringValue());
            }
            assertEquals(1, tokens.size());
            assertEquals(400, post("/token", form, basic).getStatus());
            assertInactive(tokens.get(0), basic);
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    /**
     * 为每个测试应用独立生成真实摘要和客户端标识。
     *
     * @param code 应用编码
     * @return Basic 请求头
     */
    private String register(String code) {
        var app = new Application();
        app.setTenantId(101L);
        app.setDisplayName(code);
        app.setAppCode(code);
        app.setEntryUrl("https://" + code + ".example/start");
        app.setRedirectUri(CALLBACK);
        app.setAllowedScopes("profile permissions");
        String secret = OAuthClients.rotate(app);
        orm.save(app, Application.class);
        return basic(app.getClientId(), secret);
    }

    /**
     * 编码本次测试的客户端身份。
     *
     * @param id 客户端标识
     * @param secret 客户端密钥
     * @return 完整认证头
     */
    private String basic(String id, String secret) {
        return "Basic " + Base64.getEncoder().encodeToString((id + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 构造带有查询串的回调地址和包含特殊符号的状态参数。
     *
     * @return 原始查询串
     */
    private String query() {
        return "response_type=code&client_id=" + clientId + "&redirect_uri=" + CALLBACK
                + "&scope=profile&state=example%2B1&code_challenge_method=S256&code_challenge=" + CHALLENGE;
    }

    /**
     * 从回调地址提取单次授权码，核对状态字段无损回传。
     *
     * @return 授权码
     * @throws IOException 模拟请求读写失败
     */
    private String authorize() throws IOException {
        var response = get("/authorize", query(), true, null);
        assertEquals(302, response.getStatus(), response.getContentAsString());
        String location = response.getHeader("Location");
        assertTrue(location.startsWith(CALLBACK + "&code="), location);
        var params = OAuthHttp.parse(URI.create(location).getRawQuery());
        assertEquals("example+1", params.get("state"));
        return params.get("code");
    }

    /**
     * 拼装与授权请求匹配的兑换参数。
     *
     * @param code 授权码
     * @return 单值表单
     */
    private String tokenForm(String code) {
        return "grant_type=authorization_code&code=" + code + "&redirect_uri=" + CALLBACK + "&code_verifier=" + VERIFIER;
    }

    /**
     * 通过完成授权和兑换获得访问令牌。
     *
     * @return 未撤销的令牌
     * @throws IOException 模拟请求读写失败
     */
    private String exchange() throws IOException {
        var response = post("/token", tokenForm(authorize()), basic);
        assertEquals(200, response.getStatus(), response.getContentAsString());
        var data = json(response);
        assertEquals("Bearer", data.path("token_type").stringValue());
        assertEquals("profile", data.path("scope").stringValue());
        return data.path("access_token").stringValue();
    }

    /**
     * 失效凭据不允许附带其他元数据。
     *
     * @param token 被检查的访问令牌
     * @param header 检查方认证头
     * @throws IOException 模拟请求读写失败
     */
    private void assertInactive(String token, String header) throws IOException {
        var response = post("/introspect", "token=" + token, header);
        assertEquals(JSON.valueToTree(Map.of("active", false)), json(response));
    }

    /**
     * 解码协议回复并确认禁止缓存。
     *
     * @param response 端点响应
     * @return JSON 节点
     */
    private JsonNode json(MockHttpServletResponse response) {
        assertEquals("no-store", response.getHeader("Cache-Control"));
        return JSON.readTree(response.getContentAsByteArray());
    }

    /**
     * 发起模拟 GET 请求。
     *
     * @param path 端点路径
     * @param query 查询串，可为空
     * @param signed 是否带当前会话
     * @param header 可选的 Bearer 头
     * @return 响应
     * @throws IOException 请求读写失败
     */
    private MockHttpServletResponse get(String path, String query, boolean signed, String header) throws IOException {
        var request = new MockHttpServletRequest("GET", "/org/oauth2" + path);
        request.setQueryString(query);
        if (signed) request.setCookies(new Cookie("EJ_SSO", session.getShaToken()));
        if (header != null) request.addHeader("Authorization", header);
        return send(request, path);
    }

    /**
     * 发起模拟 POST 表单，区分浏览器标识和客户端认证，退出请求带上登录时取得的会话。
     *
     * @param path 端点路径
     * @param form 表单内容
     * @param header 浏览器标记、Basic 头或空
     * @return 响应
     * @throws IOException 请求读写失败
     */
    private MockHttpServletResponse post(String path, String form, String header) throws IOException {
        var request = new MockHttpServletRequest("POST", "/org/oauth2" + path);
        request.setContentType("application/x-www-form-urlencoded");
        request.setContent(form.getBytes(StandardCharsets.UTF_8));
        if ("browser".equals(header)) {
            request.addHeader("X-Easy4j-SSO", "1");
            if ("/logout".equals(path)) request.setCookies(new Cookie("EJ_SSO", session.getShaToken()));
        } else if (header != null) {
            request.addHeader("Authorization", header);
        }
        return send(request, path);
    }

    /**
     * 在非根上下文调用 Servlet，验证路径、协议和 Cookie 行为。
     *
     * @param request 当前构造的请求
     * @param path 应用内路径
     * @return 调用响应
     * @throws IOException 请求读写失败
     */
    private MockHttpServletResponse send(MockHttpServletRequest request, String path) throws IOException {
        request.setPathInfo(path);
        request.setSecure(true);
        request.setContextPath("/org");
        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }
}
