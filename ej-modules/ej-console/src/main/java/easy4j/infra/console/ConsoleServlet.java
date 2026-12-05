package easy4j.infra.console;

import easy4j.infra.common.utils.servletmvc.Easy4jServlet;

/** 提供同源静态资源和控制台查询接口。 */
public class ConsoleServlet extends Easy4jServlet {
    public ConsoleServlet() {
        super("easy4j-console-ui");
        setObtainClasses(new Class[]{LogController.class, SnapshotController.class, RuntimeController.class, OverviewController.class});
        setRedirectHome("index.html");
    }
}
