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

    /**
     * 以独立方式创建控制台 Servlet，保留原有的默认入口。
     */
    public ConsoleServlet() {
        this(null);
    }

    /**
     * 创建与指定 Spring 应用绑定的控制台 Servlet，并登记控制器和首页。
     *
     * @param context 本次处理所属的上下文
     */
    ConsoleServlet(ApplicationContext context) {
        super("easy4j-console-ui");
        setObtainClasses(new Class[]{LogController.class, SnapshotController.class, RuntimeController.class, OverviewController.class, ManagementController.class});
        this.context = context;
        setRedirectHome("index.html");
    }

    /**
     * 在所属应用上下文作用域内处理请求，保证控制器查询使用该应用的配置和 Bean。
     *
     * @param request 当前请求
     * @param response 当前响应
     */
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        // 控制台由 Servlet 直接分发请求，进入控制器前需要显式绑定所属应用。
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
