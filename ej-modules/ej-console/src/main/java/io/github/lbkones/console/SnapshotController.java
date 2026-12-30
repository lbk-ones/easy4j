/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.console;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import org.springframework.util.ClassUtils;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Date;

import java.util.List;
import static io.github.lbkones.console.ConsoleResponses.*;

/**
 * 只读查询当前数据库中的锁和幂等记录。
 */
@Slf4j
public class SnapshotController {
    /**
     * 读取幂等记录，为页面提供已掩码的键和到期状态。
     *
     * @return 幂等快照或不可用原因
     */
    @UMapping(url = "/api/idempotency", method = MethodType.GET)
    public Snapshot<Expiration> idempotency() {
        if (!ClassUtils.isPresent("io.github.lbkones.idempotent.WebIdempotent", getClass().getClassLoader())) {
            return new Snapshot<>(false, "幂等模块未安装", null, null, null, null, null);
        }
        /*
         * 不返回完整业务键，避免在列表中暴露敏感信息。
         */
        try {
            return query("select ide_key, expire_date from sys_key_idempotent order by expire_date", true);
        } catch (Exception e) {
            log.warn("查询幂等记录失败", e);
            return new Snapshot<>(false, "幂等数据库记录不可用", null, null, null, null, null);
        }
    }

    /**
     * 读取当前数据库中的锁记录。
     *
     * @return 数据库锁快照或不可用原因
     */
    @UMapping(url = "/api/locks", method = MethodType.GET)
    public Snapshot<Expiration> locks() {
        try {
            return query("select id, create_date, expire_date, remark from sys_lock order by expire_date", false);
        } catch (Exception e) {
            log.warn("查询数据库锁失败", e);
            return new Snapshot<>(false, "数据库锁记录不可用", null, null, null, null, null);
        }
    }

    /**
     * 从所属应用的数据源获取连接，限制查询条数和运行时间并返回快照。
     *
     * @param sql 待执行的只读查询语句
     * @param idempotency 是否查询幂等记录，用于确定快照展示范围
     * @return 控制台快照记录
     * @throws Exception 读取配置或查询数据库失败时抛出，调用方转换为模块不可用提示
     */
    private Snapshot<Expiration> query(String sql, boolean idempotency) throws Exception {
        DataSource source = Easy4j.currentApplicationContext().getBean(DataSource.class);
        /*
         * 查询和判断下一页共用本次读取的上限，避免配置在两步之间刷新导致误判。
         */
        int limit = Math.min(200, Math.max(1, Easy4j.getConsoleProperties().getMaxPageSize()));
        List<Expiration> records = new ArrayList<>();
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            statement.setMaxRows(limit + 1);
            statement.setQueryTimeout(5);
            try (ResultSet result = statement.executeQuery(sql)) {
                while (result.next()) {
                    String key = result.getString(1);
                    Date expires = result.getTimestamp(idempotency ? 2 : 3);
                    long now = System.currentTimeMillis();
                    String status = expires == null ? "无到期时间" : expires.getTime() < now ? "已过期" : "未到期";
                    Long remaining = expires == null ? null : Math.max(0, (expires.getTime() - now) / 1000);
                    if (idempotency) {
                        records.add(new Expiration(mask(key), expires, status, remaining));
                    } else {
                        records.add(new Lock(key, expires, status, remaining, result.getTimestamp(2), result.getString(4)));
                    }
                }
            }
        }
        boolean hasMore = records.size() > limit;
        if (hasMore) {
            records.remove(records.size() - 1);
        }
        String scope = idempotency ? "DB 当前记录" : "业务数据库当前记录";
        return new Snapshot<>(true, null, scope, records, limit, hasMore, null);
    }

    private String mask(String key) {
        if (key == null || key.length() < 9) {
            return "***";
        }
        return key.substring(0, 4) + "…" + key.substring(key.length() - 4);
    }
}
