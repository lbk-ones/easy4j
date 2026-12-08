package example.console;

import easy4j.infra.log.RequestLog;
import easy4j.infra.log.operate.OperateLog;
import easy4j.module.idempotent.WebIdempotent;
import easy4j.module.idempotent.StorageTypeEnum;
import easy4j.infra.context.Easy4jContextFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 生成控制台可查询的请求日志、操作日志和幂等记录。
 */
@RestController
public class ExampleController {
    @GetMapping("/example/ping")
    @RequestLog(tag = "example-ping", tagDesc = "示例请求")
    public Map<String, String> ping() {
        return Map.of("message", "ok");
    }

    @PostMapping("/example/order")
    @RequestLog(tag = "example-order")
    @OperateLog(module = "example", action = "create", description = "创建示例订单")
    // 使用数据库和全局幂等，方便不带登录令牌的本地请求观察记录。
    @WebIdempotent(globalIdempotent = true, storageType = StorageTypeEnum.DB)
    public Map<String, String> order() throws InterruptedException {
        // 保留短暂执行窗口，方便在页面查看当前幂等记录。
        Thread.sleep(3000);
        return Map.of("result", "created");
    }

    @PostMapping("/example/lock")
    public Map<String, String> lock() {
        Easy4jContextFactory.sysLock().lock("console-example-lock", 5, "控制台示例锁");
        return Map.of("result", "locked");
    }

    @PostMapping("/example/unlock")
    public Map<String, String> unlock() {
        Easy4jContextFactory.sysLock().unLock("console-example-lock");
        return Map.of("result", "unlocked");
    }
}
