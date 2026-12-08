package easy4j.infra.console;

import easy4j.infra.common.utils.servletmvc.Easy4jServlet;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 提供同源静态资源和控制台查询接口。
 */
public class ConsoleServlet extends Easy4jServlet {
    public ConsoleServlet() {
        super("easy4j-console-ui");
        setObtainClasses(new Class[]{LogController.class, SnapshotController.class, RuntimeController.class, OverviewController.class, ManagementController.class});
        setRedirectHome("index.html");
    }

    @Override
    protected void setResponseHeaders(HttpServletResponse response, String resourcePath) {
        super.setResponseHeaders(response, resourcePath);
        if ("index.html".equals(resourcePath)) {
            // 首页引用带哈希的资源，重新验证首页可避免升级后继续加载旧入口。
            response.setHeader("Cache-Control", "no-cache");
            response.setDateHeader("Expires", 0);
        }
    }
}
