package io.github.lbkones.sauth.oauth;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.io.IoUtil;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 为同一个授权服务装载登录和工作台资源。模板与样式仅在启动时读取，关闭资源后
 * 保存不可变文本。请求线程只处理本次登录页的定制结果，实例随 Servlet 一同释放。
 */
public final class OAuthPortal {
    private static final Pattern SLOT = Pattern.compile("\\{\\{(screen|tenant|title|hint|logo)}}");
    private static final String ROOT = "sauth/oauth2/";
    private final String portal;
    private final String login;
    private final String form;
    private final String css;
    private final String title;
    private final String hint;
    private final String logo;
    private final OAuthPortalCustomizer customizer;

    /**
     * 加载内置模板和选配的应用资源。自定义页面或样式配置错误时在启动阶段报告，
     * 避免丢失定制内容后继续提供与预期不符的登录界面。
     *
     * @param settings 当前授权服务器配置，不可为空
     * @param customizer 应用提供的线程安全定制器，可为空
     * @throws EasyException 资源路径或标志图片地址无效，或模板内容为空
     * @throws UncheckedIOException 模板或样式不可读
     */
    public OAuthPortal(SauthProperties.OAuth2 settings, OAuthPortalCustomizer customizer) {
        portal = resource(ROOT + "portal.html", ".html");
        form = resource(ROOT + "login-form.html", ".html");
        login = StrUtil.isBlank(settings.getPortalTemplate())
                ? portal : resource(settings.getPortalTemplate(), ".html");
        css = StrUtil.isBlank(settings.getPortalCss()) ? "" : resource(settings.getPortalCss(), ".css");
        title = HtmlUtils.htmlEscape(StrUtil.blankToDefault(settings.getPortalTitle(), "统一登录"),
                StandardCharsets.UTF_8.name());
        hint = HtmlUtils.htmlEscape(StrUtil.blankToDefault(settings.getPortalHint(), "使用你的组织账号继续"),
                StandardCharsets.UTF_8.name());
        /*
         * 图片同时用于页签图标和品牌标志，仅允许引用页面相对路径或站内绝对路径。
         * 排除协议、网络路径及可能被浏览器重新解释为斜线的反斜线。
         */
        String path = StrUtil.blankToDefault(settings.getPortalLogo(), "./brand.svg");
        CheckUtils.checkTrue(path.startsWith("//") || !path.matches("[\\p{L}\\p{N}._~/?&=%+-]+"),
                "请为 portal-logo 指定同源图片路径");
        logo = HtmlUtils.htmlEscape(path, StandardCharsets.UTF_8.name());
        this.customizer = customizer;
    }

    /**
     * 加载指定类型的 UTF-8 资源，只接受应用类路径。模板不能通过网络或文件系统路径获取。
     *
     * @param location 启动配置中的资源名，可带 classpath 前缀
     * @param suffix 预期扩展名，包含前导点
     * @return 完整的资源文本
     * @throws EasyException 路径或扩展名无效，或资源内容为空
     * @throws UncheckedIOException 资源不存在或读取失败
     */
    private static String resource(String location, String suffix) {
        String path = location.startsWith("classpath:") ? location.substring("classpath:".length()) : location;
        CheckUtils.checkTrue(!path.endsWith(suffix) || path.contains("..") || path.contains(":")
                || path.contains("\\") || path.startsWith("//"), "请检查登录页资源路径和扩展名");
        try (var stream = new ClassPathResource(path).getInputStream()) {
            String text = IoUtil.readUtf8(stream);
            CheckUtils.checkTrue(StrUtil.isBlank(text), "登录页资源为空");
            return text;
        } catch (IOException failure) {
            throw new UncheckedIOException("无法加载登录页资源 " + path, failure);
        }
    }

    /**
     * 渲染登录页或工作台。授权请求的回调、状态、挑战等参数不传给定制器。
     * 仅允许框架登录表单作为 HTML 片段插入，其他占位符只能用于文本或带引号的属性。
     *
     * @param screen 路由选定的 login 或 workbench
     * @param tenantId 目标租户，可为空
     * @param params 路由解析后的单值查询参数，不可为空
     * @return 完整的 HTML 页面
     */
    String render(String screen, Long tenantId, Map<String, String> params) {
        boolean isLogin = "login".equals(screen);
        String template = isLogin ? login : portal;
        if (isLogin && customizer != null) {
            template = StrUtil.blankToDefault(customizer.customize(tenantId, params.get("client_id"),
                    params.get("app"), template), template);
        }
        /*
         * 正文与属性只替换一轮。标题中即便包含占位符、美元符号或反斜线也只按文字输出。
         * 选择工作台时不载入应用自定义的登录模板，也不嵌入登录表单。
         */
        var values = Map.of("screen", isLogin ? "login" : "workbench",
                "tenant", tenantId == null ? "" : tenantId.toString(),
                "title", title, "hint", hint, "logo", logo);
        String html = template.replace("{{loginForm}}", isLogin ? form : "");
        return SLOT.matcher(html).replaceAll(slot -> Matcher.quoteReplacement(values.get(slot.group(1))));
    }

    /**
     * 提供应用追加的样式，由浏览器在内置样式表之后加载。
     *
     * @return 启动时读取的 CSS，未配置时为空字符串
     */
    String theme() {
        return css;
    }
}
