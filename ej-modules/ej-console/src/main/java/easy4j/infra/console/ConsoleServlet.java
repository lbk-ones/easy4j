package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.servletmvc.Easy4jServlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ApplicationContext;

import java.io.IOException;

/**
 * 提供同源静态资源和控制台查询接口。
 */
public class ConsoleServlet extends Easy4jServlet {
    private final ApplicationContext context;

    public ConsoleServlet() {
        this(null);
    }

    ConsoleServlet(ApplicationContext context) {
        super("easy4j-console-ui");
        setObtainClasses(new Class[]{LogController.class, SnapshotController.class, RuntimeController.class, OverviewController.class, ManagementController.class});
        this.context = context;
        setRedirectHome("index.html");
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        try (var scope = Easy4j.useApplicationContext(context)) {
            super.service(request, response);
        }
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
