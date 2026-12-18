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
import io.github.lbkones.common.utils.servletmvc.UParam;
import io.github.lbkones.context.api.cache.RedisMonitorQuery;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 从当前应用查询 Redis 和缓存采样，不直接访问 Redis。
 * 通过可选注册的 SPI 保留已有控制台部署方式及认证规则。
 */
public class RedisMonitorController {
    /**
     * 读取页面整体数据，首屏可用一次请求取得卡片、趋势和缓存列表。
     *
     * @param minutes 查询的分钟数，为空时使用默认窗口
     * @param cacheId 标识要查看趋势的缓存，为空时汇总
     * @return 整体采样视图或不可用状态
     */
    @UMapping(url = "/api/redis/overview", method = MethodType.GET)
    public Object overview(@UParam Integer minutes, @UParam String cacheId) {
        return query(minutes, cacheId, report -> report);
    }

    /**
     * 读取两组时间序列。
     *
     * @param minutes 查询的分钟数，可为空
     * @param cacheId 缓存趋势筛选，可为空
     * @return 实例和业务趋势
     */
    @UMapping(url = "/api/redis/trends", method = MethodType.GET)
    public Object trends(@UParam Integer minutes, @UParam String cacheId) {
        return query(minutes, cacheId, report -> Map.of("available", true, "intervalMillis", report.intervalMillis(),
                "instanceTrend", report.instanceTrend(), "cacheTrend", report.cacheTrend()));
    }

    /**
     * 分页读取采样到的业务缓存。缓存数量受 Redis 模块登记上限约束。
     *
     * @param minutes 查询的分钟数，可为空
     * @param page 从一开始的页号，可为空
     * @param pageSize 每页条数，可为空，受控制台上限限制
     * @return 分页结果
     */
    @UMapping(url = "/api/redis/caches", method = MethodType.GET)
    public Object caches(@UParam Integer minutes, @UParam Integer page, @UParam Integer pageSize) {
        return query(minutes, null, report -> {
            int configured = Easy4j.getEjSysProperties().getConsole().getMaxPageSize();
            int size = Math.min(Math.max(1, configured), pageSize == null ? 20 : Math.max(1, pageSize));
            int current = page == null ? 1 : Math.max(1, page);
            int from = (int) Math.min((current - 1L) * size, report.caches().size());
            int to = (int) Math.min(from + (long) size, report.caches().size());
            return Map.of("available", true, "records", report.caches().subList(from, to),
                    "total", report.caches().size(), "page", current, "pageSize", size);
        });
    }

    /**
     * 读取当前配置的连接节点，首期使用一个应用连接的采样结果。
     *
     * @return 采样节点列表
     */
    @UMapping(url = "/api/redis/nodes", method = MethodType.GET)
    public Object nodes() {
        return query(null, null, report ->
                Map.of("available", true, "records", report.node() == null ? List.of() : List.of(report.node())));
    }

    /**
     * 在控制台所属应用中找到提供者，兼容未安装 ej-redis 或未启用采样的部署。
     *
     * @param minutes 查询窗口，可为空
     * @param cacheId 缓存标识，可为空
     * @param mapper 从快照中取所需的只读结果
     * @return 映射后的采样结果或不可用说明
     */
    private static Object query(Integer minutes, String cacheId, Function<RedisMonitorQuery.Report, Object> mapper) {
        var context = Easy4j.currentApplicationContext();
        var monitor = context == null ? null : context.getBeanProvider(RedisMonitorQuery.class).getIfUnique();
        if (monitor == null) {
            return Map.of("available", false, "message", "当前应用未安装 Redis 监控采样");
        }
        var report = monitor.report(minutes, cacheId);
        return report.available() ? mapper.apply(report)
                : Map.of("available", false, "message", report.message());
    }
}
