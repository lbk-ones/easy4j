package io.github.lbkones.sauth.oauth;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.sauth.login.LoginGuard;
import io.github.lbkones.sauth.login.LoginAccount;
import io.github.lbkones.sauth.login.LoginDenied;

import io.github.lbkones.context.ThreadEasy4jContext;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 内置 OAuth2 服务的独立 Servlet，协议 JSON 不经过业务响应包装。
 * 页面资源只从白名单读取，浏览器登录与应用后端认证使用不同入口。实例由容器并发调用。
 */
@Slf4j
@RequiredArgsConstructor
public final class OAuthServlet extends HttpServlet {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<String, String> ASSETS = Map.of("/portal.css", "text/css",
            "/portal.js", "text/javascript", "/brand.svg", "image/svg+xml");
    private static final Set<String> CLIENT_ENDPOINTS = Set.of("/token", "/introspect", "/revoke");
    private final OAuthServer server;
    private final OAuthPortal portal;
    private final LoginGuard guard;

    /**
     * 独立测试和手动装配时使用默认模板和原有密码登录。
     *
     * @param server 认证服务
     */
    public OAuthServlet(OAuthServer server) {
        this(server, new OAuthPortal(new SauthProperties.OAuth2(), null), null);
    }

    /**
     * 手动装配应用模板，沿用原有密码登录。
     *
     * @param server 认证服务
     * @param portal 应用模板
     */
    public OAuthServlet(OAuthServer server, OAuthPortal portal) {
        this(server, portal, null);
    }

    /**
     * 隔离请求级会话缓存，禁止浏览器、代理及脚本缓存凭据或跨域嵌入登录页。
     *
     * @param request 容器请求
     * @param response 原始 HTTP 响应
     * @throws IOException 请求读取或响应输出失败
     */
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setCharacterEncoding(StandardCharsets.UTF_8);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; "
                + "img-src 'self' https: data:; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
        try {
            ThreadEasy4jContext.isolated(() -> {
                try {
                    route(request, response);
                    return null;
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
        } catch (LoginDenied rejected) {
            response.setStatus(rejected.getStatus());
            json(response, Map.of("error", rejected.getCode()));
        } catch (OAuthFailure failure) {
            if ("invalid_client".equals(failure.getMessage())) {
                response.setHeader("WWW-Authenticate", "Basic realm=\"Easy4j OAuth2\"");
            } else if ("invalid_token".equals(failure.getMessage())) {
                response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
            }
            response.setStatus(failure.status());
            json(response, Map.of("error", failure.getMessage()));
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        } catch (RuntimeException failure) {
            /*
             * 不拼接请求 URL、表单、客户端信息或持久层异常消息，避免诊断日志携带凭据。
             */
            log.error("OAuth2 请求处理失败，异常类型 {}", failure.getClass().getName());
            if (!response.isCommitted()) {
                response.resetBuffer();
                response.setStatus(500);
                json(response, Map.of("error", "server_error"));
            }
        }
    }

    /**
     * 限定各端点的 HTTP 方法。GET 用户信息只读取 Bearer 头，POST 请求不会从查询串读取凭据。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @throws IOException 页面资源或协议消息读写失败
     * @throws OAuthFailure 传输、路由或鉴权条件不满足
     */
    private void route(HttpServletRequest request, HttpServletResponse response) throws IOException {
        OAuthHttp.requireTls(request);
        String path = request.getPathInfo();
        if (path == null) path = "/";
        if ("POST".equals(request.getMethod())) {
            post(path, request, response);
            return;
        }
        if (!"GET".equals(request.getMethod()) || CLIENT_ENDPOINTS.contains(path) || "/logout".equals(path)) {
            throw new OAuthFailure(405, "invalid_request");
        }
        if ("/theme.css".equals(path)) {
            response.setContentType("text/css");
            response.getWriter().write(portal.theme());
            return;
        }
        if ("/login-options".equals(path)) {
            json(response, guard == null ? Map.of("identifiers", Set.of("username")) : guard.options(true));
            return;
        }
        if ("/challenge".equals(path) && guard != null) {
            json(response, guard.challenge(true, request.getRemoteAddr()));
            return;
        }
        if (ASSETS.containsKey(path)) {
            response.setContentType(ASSETS.get(path));
            response.getOutputStream().write(resource(path));
            return;
        }
        if ("/userinfo".equals(path)) {
            if (request.getQueryString() != null) throw new OAuthFailure(400, "invalid_request");
            var claims = server.introspect(null, OAuthHttp.authorization(request, true));
            if (!Boolean.TRUE.equals(claims.get("active"))) throw new OAuthFailure(401, "invalid_token");
            var profile = new LinkedHashMap<>(claims);
            profile.keySet().retainAll(Set.of("sub", "tenant_id", "user_id", "username", "name", "permissions"));
            json(response, profile);
            return;
        }
        var params = OAuthHttp.parse(request.getQueryString());
        var current = server.current(OAuthHttp.session(request));
        switch (path) {
            case "/" -> redirect(response, request.getContextPath() + "/oauth2/workbench");
            case "/authorize" -> authorize(params, current, response);
            case "/login", "/launch", "/workbench" -> enter(path, params, current, request, response);
            case "/apps" -> {
                if (current == null) throw new OAuthFailure(401, "login_required");
                json(response, current.workbench());
            }
            default -> throw new OAuthFailure(404, "not_found");
        }
    }

    /**
     * 处理工作台和指定应用直达，禁止任意 returnUrl。全局客户端标识可自动定位租户。
     *
     * @param path 当前页面路径
     * @param params 单值查询参数
     * @param current 当前浏览器主体，未登录时为空
     * @param request 用于获取实际应用上下文
     * @param response 返回登录页、应用工作台或已登记入口
     * @throws IOException 页面写入失败
     * @throws OAuthFailure 请求歧义、租户不符或应用访问被拒
     */
    private void enter(String path, Map<String, String> params, OAuthServer.Principal current,
                       HttpServletRequest request, HttpServletResponse response) throws IOException {
        String client = params.get("client_id");
        String code = params.get("app");
        Long tenant = OAuthHttp.tenant(params);
        if (code != null && client != null || "/launch".equals(path) && code == null && client == null) {
            throw new OAuthFailure(400, "invalid_request");
        }
        if (client != null) {
            Long owner = server.target(client, null).getTenantId();
            if (tenant != null && !tenant.equals(owner)) throw new OAuthFailure(400, "invalid_request");
            tenant = owner;
        }
        if (current == null || !current.accepts(tenant)) {
            page(response, "login", tenant, params);
        } else if (code != null || client != null) {
            redirect(response, current.entry(code, client));
        } else if ("/workbench".equals(path)) {
            page(response, "workbench", null, params);
        } else {
            redirect(response, request.getContextPath() + "/oauth2/workbench");
        }
    }

    /**
     * 只有精确核对回调和状态参数后才允许返回授权结果。缺少会话时原地展示登录页，
     * 登录成功重新加载同一请求，避免把回跳地址交给浏览器表单。
     *
     * @param params 授权请求字段
     * @param current 当前登录主体，未登录时为空
     * @param response 已登记回调的成功或错误响应，或登录页
     * @throws IOException 页面写入失败
     * @throws OAuthFailure 客户端、状态或回调无法验证
     */
    private void authorize(Map<String, String> params, OAuthServer.Principal current,
                           HttpServletResponse response) throws IOException {
        String callback = OAuthHttp.required(params, "redirect_uri", 1024);
        String state = OAuthHttp.required(params, "state", 512);
        var app = server.target(params.get("client_id"), callback);
        String result;
        try {
            String scope = server.validate(app, params);
            if (current == null || !current.accepts(app.getTenantId())) {
                page(response, "login", app.getTenantId(), params);
                return;
            }
            result = "code=" + server.authorize(app, current, scope, params.get("code_challenge"));
        } catch (OAuthFailure rejected) {
            result = "error=" + rejected.getMessage();
        }
        redirect(response, callback + (callback.contains("?") ? "&" : "?")
                + result + "&state=" + URLEncoder.encode(state, StandardCharsets.UTF_8));
    }

    /**
     * 登录和退出要求同源，令牌、内省和撤销要求保密客户端 Basic 认证。
     *
     * @param path POST 端点路径
     * @param request 当前请求
     * @param response 成功时返回标准令牌、内省结果或空响应
     * @throws IOException 表单读取或响应写入失败
     * @throws OAuthFailure 客户端认证、授权码或请求不合法
     */
    private void post(String path, HttpServletRequest request, HttpServletResponse response) throws IOException {
        if ("/login".equals(path) || "/logout".equals(path) || "/email-code".equals(path)) {
            OAuthHttp.sameOrigin(request);
            var form = OAuthHttp.form(request);
            String previous = OAuthHttp.session(request);
            if ("/logout".equals(path)) {
                server.logout(previous);
                OAuthHttp.cookie(request, response, null);
            } else {
                var account = new LoginAccount(true, form.get("identifier"), form.get("email_code"),
                        form.get("challenge_id"), form.get("captcha"), form.get("slider"), form.get("new_password"));
                account.setUsername(OAuthHttp.required(form, "username", 254));
                account.setTenantId(OAuthHttp.tenant(form));
                account.setIp(request.getRemoteAddr());
                account.setUserAgent(StrUtil.subPre(request.getHeader("User-Agent"), 512));
                if ("/email-code".equals(path)) {
                    if (guard == null) throw new OAuthFailure(400, "email_unavailable");
                    guard.send(account);
                    response.setStatus(204);
                    return;
                }
                if (StrUtil.isBlank(account.getEmailCode())) {
                    account.setPassword(OAuthHttp.required(form, "password", 256));
                } else if (guard == null || !guard.policy(true).usesMail() || form.containsKey("password")) {
                    throw new OAuthFailure(400, "invalid_request");
                }
                String key = server.login(account);
                if (!key.equals(previous)) server.logout(previous);
                OAuthHttp.cookie(request, response, key);
            }
            response.setStatus(204);
            return;
        }
        if (!CLIENT_ENDPOINTS.contains(path)) throw new OAuthFailure(405, "invalid_request");
        String[] credentials = OAuthHttp.basic(request);
        var app = server.authenticate(credentials[0], credentials[1]);
        var form = OAuthHttp.form(request);
        if (form.containsKey("client_secret")
                || form.containsKey("client_id") && !app.getClientId().equals(form.get("client_id"))) {
            throw new OAuthFailure(400, "invalid_request");
        }
        switch (path) {
            case "/token" -> json(response, server.token(app, form));
            case "/introspect" -> json(response, server.introspect(app, OAuthHttp.required(form, "token", 8192)));
            case "/revoke" -> {
                server.revoke(app, OAuthHttp.required(form, "token", 8192));
                response.setStatus(200);
            }
            default -> throw new OAuthFailure(404, "not_found");
        }
    }

    /**
     * 使用内部模板和数字租户标识生成页面，任何应用文案均由前端作为纯文本插入。
     *
     * @param response 当前响应
     * @param screen 内部指定的登录或工作台模式
     * @param tenant 可选的已核对租户
     * @param params 已解析的请求参数，定制器只接收筛选后的应用标识
     * @throws IOException 模板读取或页面写入失败
     */
    private void page(HttpServletResponse response, String screen, Long tenant,
                      Map<String, String> params) throws IOException {
        String html = portal.render(screen, tenant, params);
        response.setContentType("text/html");
        response.getWriter().write(html);
    }

    /**
     * 读取随模块打包的固定资源并及时关闭输入流。
     *
     * @param name 由模板入口或资源白名单确定的相对名称
     * @return 资源字节
     * @throws IOException 读取异常
     * @throws OAuthFailure 资源未打包
     */
    private byte[] resource(String name) throws IOException {
        try (var input = OAuthServlet.class.getResourceAsStream("/sauth/oauth2" + name)) {
            if (input == null) throw new OAuthFailure(404, "not_found");
            return input.readAllBytes();
        }
    }

    /**
     * 只发送已校验的登记地址或应用内路径，不通过容器改写 URL 附加会话编号。
     *
     * @param response 当前响应
     * @param location 已验证的目标
     */
    private void redirect(HttpServletResponse response, String location) {
        response.setStatus(302);
        response.setHeader("Location", location);
    }

    /**
     * 协议时间戳保持 JSON 数字，绕过业务层的大整数转字符串设置。
     *
     * @param response 当前响应
     * @param value 已筛选的响应字段
     * @throws IOException 输出失败
     */
    private void json(HttpServletResponse response, Map<String, ?> value) throws IOException {
        response.setContentType("application/json");
        response.getOutputStream().write(JSON.writeValueAsBytes(value));
    }
}
