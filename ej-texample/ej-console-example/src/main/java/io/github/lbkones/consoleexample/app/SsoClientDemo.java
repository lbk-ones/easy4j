package io.github.lbkones.consoleexample.app;

import io.github.lbkones.sauthadmin.AccessManagement;
import io.github.lbkones.sauth.oauth.OAuthClients;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.time.SystemClock;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本机订单和报表应用的保密客户端示例。按真实 HTTP 协议向同进程授权端换码和内省。
 * 客户端密钥在进程内存中保存，演示结束立即撤销访问令牌，不建立长期业务会话。
 */
@Component
@Profile("sauth-demo & !sauth-client")
@ConditionalOnProperty(name = {"easy4j.sauth.rbac-enabled", "easy4j.sauth.oauth2.server-enabled"}, havingValue = "true")
public class SsoClientDemo extends HttpServlet {
    private static final String ORDERS = "/example/orders";
    private static final String REPORTS = "/example/reports";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final Environment environment;

    /**
     * 在容器启动后按实际端口登记回调，不使用未经校验的 Host 请求头。
     *
     * @param environment 示例应用环境
     */
    public SsoClientDemo(Environment environment) {
        this.environment = environment;
    }

    /**
     * 将示例客户端与授权服务器注册到不同路径，确保业务端看不到 OAuth2 路径的 Cookie。
     *
     * @return 由容器管理的订单和报表示例入口
     */
    @Bean
    public ServletRegistrationBean<SsoClientDemo> demoCallbackServlet() {
        var registration = new ServletRegistrationBean<>(this, ORDERS + "/*", REPORTS + "/*");
        registration.setLoadOnStartup(1);
        return registration;
    }

    /**
     * 为两个独立的客户端登记不同的入口和回调，按应用和租户隔离凭据。
     *
     * @param admin 受信任的本地初始化入口
     * @param app 已填写租户和名称的新增应用命令
     */
    void register(AccessManagement admin, AccessManagement.Command app) {
        int port = environment.getRequiredProperty("local.server.port", Integer.class);
        String base = "http://127.0.0.1:" + port + getServletContext().getContextPath();
        String tenant = app.getTenantId().toString();
        String path = "reports".equals(app.getCode()) ? REPORTS : ORDERS;
        app.setEntryUrl(base + path + "/start?tenant=" + tenant);
        app.setRedirectUri(base + path + "/callback");
        app.setAllowedScopes("profile permissions");
        app.setCreateOnly(true);
        var receipt = admin.executeWithResult(app, "demo");
        clients.put(path + ":" + tenant, new Client(base, (String) receipt.get("clientId"),
                (String) receipt.get("clientSecret")));
    }

    /**
     * 隔离每个租户的应用凭据，避免在自动生成的字符串表示中携带密钥。
     */
    private static final class Client {
        private final String base;
        private final String id;
        private final String basic;

        /**
         * 生成后端专用 Basic 认证头，授权请求只暴露客户端标识。
         *
         * @param base 固定回环地址
         * @param id 应用标识
         * @param secret 本次登记产生的随机密钥
         */
        Client(String base, String id, String secret) {
            this.base = base;
            this.id = id;
            this.basic = "Basic " + Base64.getEncoder()
                    .encodeToString((id + ":" + secret).getBytes(StandardCharsets.US_ASCII));
        }

        /**
         * 仅请求本机固定端点，不跟随重定向，防止将凭据带到其他主机。
         *
         * @param endpoint 代码内固定的认证端点
         * @param form 已编码的表单
         * @return 解析后的回执，撤销请求返回空节点
         * @throws IOException 连接、协议或授权失败
         */
        JsonNode post(String endpoint, String form) throws IOException {
            var connection = (HttpURLConnection) URI.create(base + "/oauth2/" + endpoint)
                    .toURL().openConnection(Proxy.NO_PROXY);
            try {
                connection.setConnectTimeout(2000);
                connection.setReadTimeout(4000);
                connection.setInstanceFollowRedirects(false);
                connection.setDoOutput(true);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Authorization", basic);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (var output = connection.getOutputStream()) {
                    output.write(form.getBytes(StandardCharsets.UTF_8));
                }
                if (connection.getResponseCode() != 200) throw new IOException("示例应用授权请求失败");
                try (var input = connection.getInputStream()) {
                    return "revoke".equals(endpoint) ? JSON.nullNode() : JSON.readTree(input);
                }
            } finally {
                connection.disconnect();
            }
        }
    }

    /**
     * 在当前应用的服务端会话中保留一次授权请求，校验完成后立即移除。
     *
     * @param tenant 目标租户
     * @param state 防止跨会话回放的随机值
     * @param verifier 只在客户端后端保存的 PKCE 原文
     * @param expiresAt 到期毫秒时间戳
     */
    private record Pending(String tenant, String state, String verifier, long expiresAt) {
    }

    /**
     * 按应用路径隔离授权请求与回执。演示从发起授权、校验状态到读取一次身份回执的完整链路。
     *
     * @param request 当前浏览器请求
     * @param response 只向用户展示姓名和授权结果，不输出任何访问令牌
     * @throws IOException 连接或页面写入失败
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; "
                + "img-src 'self'; base-uri 'none'; frame-ancestors 'none'");
        /*
         * 两个示例共用一个 Servlet 容器，不能互相消费对方的 state 或读取对方的内省回执。
         * 路径由 Servlet 映射提供，禁用查询参数指定回调地址。
         */
        String path = request.getServletPath();
        String stateKey = path + ".pending";
        String resultKey = path + ".result";
        String route = request.getPathInfo();
        if ("/start".equals(route)) {
            String tenant = request.getParameter("tenant");
            var client = tenant == null ? null : clients.get(path + ":" + tenant);
            if (client == null) {
                response.sendError(404);
                return;
            }
            String verifier = OAuthClients.randomValue();
            String state = OAuthClients.randomValue();
            String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(DigestUtil.sha256().digest(verifier));
            request.getSession().setAttribute(stateKey, new Pending(tenant, state, verifier, SystemClock.now() + 300_000));
            response.sendRedirect(client.base + "/oauth2/authorize?response_type=code&scope=profile+permissions"
                    + "&client_id=" + client.id + "&state=" + state + "&code_challenge_method=S256"
                    + "&code_challenge=" + challenge + "&redirect_uri=" + encode(client.base + path + "/callback"));
            return;
        }
        HttpSession session = request.getSession(false);
        if ("/callback".equals(route) && session != null) {
            Pending pending = (Pending) session.getAttribute(stateKey);
            session.removeAttribute(stateKey);
            String code = request.getParameter("code");
            if (pending == null || pending.expiresAt() <= SystemClock.now() || code == null
                    || !pending.state().equals(request.getParameter("state"))) {
                response.sendError(403);
                return;
            }
            /*
             * 后端换码、核对受众和租户，再用一次重定向从地址栏清除临时授权码。
             */
            var client = clients.get(path + ":" + pending.tenant());
            try {
                var receipt = client.post("token", "grant_type=authorization_code&code=" + encode(code)
                        + "&redirect_uri=" + encode(client.base + path + "/callback")
                        + "&code_verifier=" + pending.verifier());
                String form = "token=" + encode(receipt.path("access_token").stringValue());
                JsonNode claims;
                try {
                    claims = client.post("introspect", form);
                } finally {
                    client.post("revoke", form);
                }
                if (!claims.path("active").asBoolean() || !client.id.equals(claims.path("aud").stringValue())
                        || !pending.tenant().equals(claims.path("tenant_id").asString())) {
                    response.sendError(403);
                    return;
                }
                session.setAttribute(resultKey, claims);
            } catch (IOException failure) {
                response.sendError(502, "应用授权失败，请检查应用密钥和回调配置");
                return;
            }
            response.sendRedirect(client.base + path + "/welcome");
            return;
        }
        if ("/welcome".equals(route) && session != null && session.getAttribute(resultKey) instanceof JsonNode claims) {
            session.removeAttribute(resultKey);
            boolean report = REPORTS.equals(path);
            String title = report ? "报表中心" : "订单工作台";
            String required = report ? "report:read" : "order:read";
            boolean allowed = false;
            for (var permission : claims.path("permissions")) {
                if (required.equals(permission.stringValue())) allowed = true;
            }
            String granted = report ? "可查看本月销售报表" : "可查询订单 SO-2026-001、SO-2026-002";
            String denied = report ? "本账号未获查看报表权限" : "本账号未获查询订单权限";
            response.setContentType("text/html;charset=UTF-8");
            response.getWriter().write("""
                    <!doctype html><html lang="zh-CN"><meta charset="utf-8">
                    <meta name="viewport" content="width=device-width,initial-scale=1">
                    <title>%s · Easy4j</title>
                    <style>body{margin:0;background:#f5f5fb;color:#251b3d;font:16px system-ui;display:grid;
                    place-items:center;min-height:100svh}main{width:min(420px,75vw);padding:38px;background:white;
                    border-radius:18px;box-shadow:0 15px 60px #28145312}span{color:#197966;font-size:14px}
                    a{color:#6630ce}p{line-height:1.8;color:#625b71;margin:22px 0}</style>
                    <main><img src="../../oauth2/brand.svg" width="114" alt="Easy4j"><h1>%s</h1>
                    <span>单点登录成功</span><p>%s · 租户 %s<br>%s</p><a href="../../oauth2/workbench">返回应用工作台</a></main>
                    </html>
                    """.formatted(title, title, HtmlUtils.htmlEscape(claims.path("name").asString()),
                    HtmlUtils.htmlEscape(claims.path("tenant_id").asString()),
                    allowed ? granted : denied));
            return;
        }
        response.sendRedirect(request.getContextPath() + "/oauth2/workbench");
    }

    /**
     * 编码单个查询或表单字段，不将参数值解释为额外字段。
     *
     * @param value 待编码字段
     * @return UTF-8 表单编码结果
     */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
