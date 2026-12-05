package easy4j.infra.console;

import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.ServletHandler;
import easy4j.infra.common.utils.servletmvc.UrlMap;
import org.springframework.util.ClassUtils;

import java.util.List;
import java.util.Map;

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
                module("redis", "Redis", "easy4j.module.redis.Config")
        );
        handler.responseJson(Map.of("scope", "当前应用依赖", "records", modules));
    }

    private Map<String, Object> module(String id, String label, String className) {
        boolean installed = ClassUtils.isPresent(className, getClass().getClassLoader());
        return Map.of("id", id, "label", label, "installed", installed);
    }
}
