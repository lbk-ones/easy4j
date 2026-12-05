package easy4j.infra.console;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.utils.servletmvc.MethodType;
import easy4j.infra.common.utils.servletmvc.ServletHandler;
import easy4j.infra.common.utils.servletmvc.UrlMap;
import org.springframework.util.ClassUtils;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只读查询当前数据库中的锁和幂等记录。 */
@Slf4j
public class SnapshotController {
    @UrlMap(url = "/api/idempotency", method = MethodType.GET)
    public void idempotency(ServletHandler handler) throws Exception {
        if (!ClassUtils.isPresent("easy4j.module.idempotent.WebIdempotent", getClass().getClassLoader())) {
            handler.responseJson(Map.of("available", false, "message", "幂等模块未安装"));
            return;
        }
        // 不返回完整业务键，避免在列表中暴露敏感信息。
        try {
            List<Map<String, Object>> rows = query("select ide_key, expire_date from sys_key_idempotent order by expire_date", true);
            handler.responseJson(snapshot("DB 当前记录", rows));
        } catch (Exception e) {
            log.warn("查询幂等记录失败", e);
            handler.responseJson(Map.of("available", false, "message", "幂等数据库记录不可用"));
        }
    }

    @UrlMap(url = "/api/locks", method = MethodType.GET)
    public void locks(ServletHandler handler) throws Exception {
        try {
            List<Map<String, Object>> rows = query("select id, create_date, expire_date, remark from sys_lock order by expire_date", false);
            handler.responseJson(snapshot("业务数据库当前记录", rows));
        } catch (Exception e) {
            log.warn("查询数据库锁失败", e);
            handler.responseJson(Map.of("available", false, "message", "数据库锁记录不可用"));
        }
    }

    private List<Map<String, Object>> query(String sql, boolean idempotency) throws Exception {
        DataSource source = Easy4j.applicationContext.getBean(DataSource.class);
        int maxRows = maxRows();
        List<Map<String, Object>> records = new ArrayList<>();
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            statement.setMaxRows(maxRows + 1);
            statement.setQueryTimeout(5);
            try (ResultSet result = statement.executeQuery(sql)) {
                while (result.next()) {
                    Map<String, Object> record = new LinkedHashMap<>();
                    String key = result.getString(1);
                    record.put("key", idempotency ? mask(key) : key);
                    Date expires = result.getTimestamp(idempotency ? 2 : 3);
                    record.put("expireDate", expires);
                    record.put("status", expires == null ? "无到期时间" : expires.before(new Date()) ? "已过期" : "未到期");
                    if (expires != null) {
                        record.put("remainingSeconds", Math.max(0, (expires.getTime() - System.currentTimeMillis()) / 1000));
                    }
                    if (!idempotency) {
                        record.put("createDate", result.getTimestamp(2));
                        record.put("remark", result.getString(4));
                    }
                    records.add(record);
                }
            }
        }
        return records;
    }

    private Map<String, Object> snapshot(String scope, List<Map<String, Object>> records) {
        int limit = maxRows();
        boolean hasMore = records.size() > limit;
        if (hasMore) {
            records.remove(records.size() - 1);
        }
        return Map.of("available", true, "scope", scope, "records", records, "limit", limit, "hasMore", hasMore);
    }

    private int maxRows() {
        return Math.min(200, Math.max(1, Easy4j.getEjSysProperties().getConsole().getMaxPageSize()));
    }

    private String mask(String key) {
        if (key == null || key.length() < 9) {
            return "***";
        }
        return key.substring(0, 4) + "…" + key.substring(key.length() - 4);
    }
}
