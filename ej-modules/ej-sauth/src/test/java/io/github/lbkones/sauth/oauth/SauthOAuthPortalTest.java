package io.github.lbkones.sauth.oauth;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.common.exception.EasyException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 覆盖应用定制登录模板、按请求切换品牌、内置工作台隔离与无效资源的失败路径。
 * 每个用例单独构建配置，测试资源只在当前请求中使用。
 */
class SauthOAuthPortalTest {
    /**
     * 走部署到子路径的真实 Servlet 入口。应用模板复用内置登录表单时，
     * 标题中的引号、占位符和替换表达式应按纯文字显示。
     *
     * @throws IOException 模拟请求或模板输出失败
     */
    @Test
    void renderFormWithCustomTheme() throws IOException {
        var settings = new SauthProperties.OAuth2();
        settings.setPortalTemplate("classpath:/portal/app.html");
        settings.setPortalCss("portal/app.css");
        settings.setPortalTitle("云杉 \"研发\" <中心> $1 {{tenant}}");
        settings.setPortalHint("研发 & 测试");
        settings.setPortalLogo("../assets/brand.svg?rev=1&v=2");
        var servlet = new OAuthServlet(mock(OAuthServer.class), new OAuthPortal(settings, null));

        var login = get(servlet, "/login", "tenant_id=1001&app=orders");
        String page = login.getContentAsString();
        assertEquals(200, login.getStatus());
        assertTrue(page.contains("data-screen=\"login\" data-tenant=\"1001\""));
        assertTrue(page.contains("云杉 &quot;研发&quot; &lt;中心&gt; $1 {{tenant}}"));
        assertTrue(page.contains("研发 &amp; 测试"));
        assertTrue(page.contains("../assets/brand.svg?rev=1&amp;v=2"));
        assertTrue(page.contains("class=\"custom\""));
        assertTrue(page.contains("id=\"sign-in\""));
        assertTrue(page.contains("id=\"slider\""));
        assertTrue(page.contains("id=\"new-password\""));
        assertTrue(page.contains("id=\"send-code\""));
        assertTrue(login.getHeader("Content-Security-Policy").contains("script-src 'self'"));
        assertFalse(login.getHeader("Content-Security-Policy").contains("unsafe-inline"));

        var css = get(servlet, "/theme.css", null);
        assertEquals(200, css.getStatus());
        assertTrue(css.getContentType().startsWith("text/css"));
        assertTrue(css.getContentAsString().contains("--accent: #08695f"));
    }

    /**
     * 一个服务同时为多个客户端提供登录。订单应用使用完整替换页面，
     * 未命中的请求沿用默认表单，不回显应用编码，也不影响随后渲染的工作台。
     */
    @Test
    void isolateClientOverridesAndWorkbench() {
        OAuthPortalCustomizer customizer = (tenant, client, app, template) ->
                Long.valueOf(1001).equals(tenant) && ("orders".equals(app) || "ej_orders".equals(client))
                        ? "<main>订单 {{tenant}}</main>" : null;
        var portal = new OAuthPortal(new SauthProperties.OAuth2(), customizer);
        assertEquals("<main>订单 1001</main>", portal.render("login", 1001L, Map.of("app", "orders")));
        assertEquals("<main>订单 1001</main>", portal.render("login", 1001L, Map.of("client_id", "ej_orders")));
        assertTrue(portal.render("login", 1002L, Map.of("app", "orders")).contains("id=\"sign-in\""));
        String login = portal.render("login", null, Map.of("app", "<img src=x>"));
        assertFalse(login.contains("<img src=x>"));
        assertTrue(login.contains("data-tenant=\"\""));
        assertTrue(portal.theme().isEmpty());
        String office = portal.render("workbench", 1001L, Map.of("app", "orders"));
        assertTrue(office.contains("id=\"office\""));
        assertFalse(office.contains("id=\"sign-in\""));
    }

    /**
     * 应用资源缺失、跨目录、协议相对地址或类型不匹配时应在启动阶段失败。
     */
    @Test
    void rejectInvalidResources() {
        var settings = new SauthProperties.OAuth2();
        settings.setPortalTemplate("portal/not-found.html");
        assertThrows(UncheckedIOException.class, () -> new OAuthPortal(settings, null));
        settings.setPortalTemplate("../portal/app.html");
        assertThrows(EasyException.class, () -> new OAuthPortal(settings, null));
        settings.setPortalTemplate(null);
        settings.setPortalCss("portal/app.html");
        assertThrows(EasyException.class, () -> new OAuthPortal(settings, null));
        settings.setPortalCss(null);
        for (String logo : new String[]{"//cdn.example/logo.svg", "https://cdn.example/logo.svg", "/\\other/a"}) {
            settings.setPortalLogo(logo);
            assertThrows(EasyException.class, () -> new OAuthPortal(settings, null));
        }
    }

    /**
     * 由 Servlet 分派登录页和主题请求，模拟部署在 /iam 下的 HTTPS 服务。
     *
     * @param servlet 当前用例的授权服务
     * @param path OAuth2 前缀后的路径
     * @param query 单值查询参数，可为空
     * @return 用于断言内容和响应头的模拟响应
     * @throws IOException 请求处理或内容写入失败
     */
    private MockHttpServletResponse get(OAuthServlet servlet, String path, String query) throws IOException {
        var request = new MockHttpServletRequest("GET", "/iam/oauth2" + path);
        request.setContextPath("/iam");
        request.setServletPath("/oauth2");
        request.setPathInfo(path);
        request.setQueryString(query);
        request.setSecure(true);
        var response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }
}
