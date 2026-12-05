package easy4j.infra.console;

import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.ServletHandler;
import easy4j.infra.common.utils.servletmvc.UrlMap;
import org.springframework.util.ClassUtils;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;

/** 展示模块是否已安装，实际连通性由模块页面单独检查。 */
public class OverviewController {
    @UrlMap(url = "/api/modules", method = MethodType.GET)
    public void modules(ServletHandler handler) {
        List<Map<String, Object>> modules = List.of(
                module("logs", "日志中心", "easy4j.infra.log.RequestLog"),
                module("idempotency", "幂等", "easy4j.module.idempotent.WebIdempotent"),
                module("locks", "数据库锁", "easy4j.module.lock.db.DbLockImpl"),
                module("quartz", "Quartz", "easy4j.infra.quartz.Easy4jQzScheduler"),
                module("rpc", "RPC 注册中心", "easy4j.infra.rpc.registry.jdbc.JdbcRegistry"),
                module("redis", "Redis", "easy4j.module.redis.Config"),
                availability("datasources", "数据源管理", ManagementController.hasBean("easy4j.module.datasource.dynamic.DynamicDataSource"), "多数据源未启用"),
                availability("metrics", "指标管理", ManagementController.installed("easy4j.infra.actuator.MetricsProvider") && ManagementController.hasBean("io.micrometer.core.instrument.MeterRegistry"), "指标模块未启用"),
                availability("security", "权限管理", ManagementController.hasBean("easy4j.module.sauth.core.SecurityService"), "认证模块未启用"),
                availability("flyway", "Flyway 脚本管理", Boolean.parseBoolean(easy4j.infra.base.starter.env.Easy4j.getProperty("easy4j.flyway-enable")) && ManagementController.hasBean("org.flywaydb.core.Flyway"), "Flyway 未启用")
        );
        // 根据实际 Servlet 映射判断工具入口，避免仅凭依赖存在就显示可用。
        String contextPath = handler.getRequest().getContextPath();
        var registrations = handler.getRequest().getServletContext().getServletRegistrations();
        boolean codegen = registrations.values().stream().anyMatch(registration -> registration.getMappings().contains("/e4j/cg/*"));
        String druidPath = registrations.values().stream()
                .filter(registration -> "com.alibaba.druid.support.jakarta.StatViewServlet".equals(registration.getClassName())
                        || "com.alibaba.druid.support.http.StatViewServlet".equals(registration.getClassName()))
                .flatMap(registration -> registration.getMappings().stream())
                .filter(mapping -> mapping.startsWith("/") && mapping.endsWith("/*"))
                .map(mapping -> mapping.substring(0, mapping.length() - 1) + "login.html")
                .findFirst().orElse(null);
        boolean knife4j = Boolean.parseBoolean(easy4j.infra.base.starter.env.Easy4j.getProperty("knife4j.enable"));
        List<Map<String, Object>> tools = new ArrayList<>();
        tools.add(tool("codegen", "代码生成", contextPath + "/e4j/cg/index.html", codegen));
        tools.add(tool("druid", "Druid 监控", contextPath + (druidPath == null ? "/druid/login.html" : druidPath), druidPath != null));
        tools.add(tool("knife4j", "Knife4j", contextPath + "/doc.html", knife4j));
        handler.responseJson(Map.of("scope", "当前应用依赖", "records", modules, "tools", tools));
    }

    private Map<String, Object> availability(String id, String label, boolean enabled, String reason) {
        return Map.of("id", id, "label", label, "installed", enabled, "reason", enabled ? "" : reason);
    }

    private Map<String, Object> module(String id, String label, String className) {
        boolean installed = ClassUtils.isPresent(className, getClass().getClassLoader());
        return Map.of("id", id, "label", label, "installed", installed);
    }

    private Map<String, Object> tool(String id, String label, String url, boolean available) {
        return Map.of("id", id, "label", label, "url", url, "available", available);
    }
}
