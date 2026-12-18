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
package io.github.lbkones.context.api.cache;

import java.util.List;
import java.util.Map;

/**
 * 控制台使用的 Redis 监控只读入口。实现从所属应用的历史快照查询，
 * 页面查询不触发 Redis 探测。
 */
public interface RedisMonitorQuery {
    /**
     * 读取按时间窗口及缓存过滤的快照视图。
     *
     * @param minutes 时间窗口，单位为分钟，空值使用 15 分钟
     * @param cacheId 缓存标识，为空时读取全部缓存的聚合趋势
     * @return 实例和缓存趋势以及已登记的缓存和节点
     */
    Report report(Integer minutes, String cacheId);

    /**
     * 一次查询的一致视图，时间戳单位为纪元毫秒，缺失的统计项在映射中省略。
     *
     * @param available 监控已装配且启用
     * @param message 不可用时的说明
     * @param intervalMillis 采样周期
     * @param observedAt 当前应用查询时间
     * @param node 连接节点快照，可为空
     * @param instanceMetrics 实例窗口统计
     * @param cacheMetrics 业务窗口统计
     * @param openCircuits 正在熔断或探测的实例数量
     * @param caches 应用缓存列表
     * @param instanceTrend 实例趋势
     * @param cacheTrend 应用缓存趋势
     */
    record Report(boolean available, String message, long intervalMillis, long observedAt, Node node,
                  Map<String, Double> instanceMetrics, Map<String, Double> cacheMetrics, int openCircuits,
                  List<Cache> caches, List<Point> instanceTrend, List<Point> cacheTrend) {
    }

    /**
     * 所属应用配置的 Redis 连接快照。
     *
     * @param status 连接及采集状态
     * @param sampledAt 采样时间
     * @param latencyMillis PING 往返耗时
     * @param info 白名单内的 INFO 摘要，保留整数精度
     */
    record Node(String status, long sampledAt, Double latencyMillis, Map<String, String> info) {
    }

    /**
     * 已登记缓存的窗口视图。
     *
     * @param id 当前应用内的稳定登记标识
     * @param name 缓存名称
     * @param type 普通或降级缓存
     * @param circuit 降级缓存熔断状态，普通缓存为空
     * @param counts 窗口内累计的事件增量
     * @param metrics 用计数及耗时计算的窗口指标
     */
    record Cache(String id, String name, String type, String circuit,
                 Map<String, Long> counts, Map<String, Double> metrics) {
    }

    /**
     * 一个采样点，间断期间不提供依赖该区间的数值。
     *
     * @param sampledAt 采样时间
     * @param status 数据状态
     * @param values 该采样点的数值
     */
    record Point(long sampledAt, String status, Map<String, Double> values) {
    }
}
