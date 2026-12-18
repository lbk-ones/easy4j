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
package io.github.lbkones.rpcmonitor.query;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import io.github.lbkones.common.utils.servletmvc.UParam;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.function.Function;

import static io.github.lbkones.rpcmonitor.query.RpcMonitorResponses.*;

/**
 * 通过已认证的 Servlet 提供 RPC 监控读接口。
 * 控制台和独立监控入口均使用所属应用的监控查询实现。
 */
public class RpcMonitorController {
    private static final Logger LOG = LoggerFactory.getLogger(RpcMonitorController.class);
    private static final Set<String> KINDS = Set.of("SERVER", "CLIENT", "LOCAL_SERVER", "LOCAL_CLIENT",
            "ATTEMPT", "RETRY", "FAILOVER", "SEND", "TRANSPORT");

    /**
     * 列出当前环境的实例快照及采集间隔。
     *
     * @return 快照数据或不可用原因
     */
    @UMapping(url = "/api/rpc-monitor/instances", method = MethodType.GET)
    public Instances instances() {
        return query(RpcMonitorQuery::instances, message -> new Instances(false, message, null, null, null, null));
    }

    /**
     * 查询一段时间内的 RPC 调用统计。同一请求只使用一种统计口径。
     *
     * @param minutes 查询范围的分钟数，可为空
     * @param service 精确服务名，可为空
     * @param instance 精确实例身份，可为空
     * @param kind 统计口径，可为空，缺省为服务端
     * @return 数据点、时间分辨率或不可用原因
     */
    @UMapping(url = "/api/rpc-monitor/trend", method = MethodType.GET)
    public Trend trend(@UParam Integer minutes, @UParam String service, @UParam String instance,
                       @UParam String kind) {
        if (kind != null && !kind.isBlank() && !KINDS.contains(kind)) {
            return unavailableTrend("无法识别统计口径");
        }
        return query(store -> store.trend(minutes, service, instance, kind), RpcMonitorController::unavailableTrend);
    }

    /**
     * 创建缺少趋势数据时的失败响应。
     *
     * @param message 提供给页面的故障原因
     * @return 不包含窗口字段的趋势响应
     */
    private static Trend unavailableTrend(String message) {
        return new Trend(false, message, null, null, null, null, null);
    }

    /**
     * 查询所属应用的监控库，异常细节只写入服务端日志。
     *
     * @param action 需要执行的仓储读取方法
     * @param unavailable 创建相同类型的故障响应
     * @param <T> 当前接口的响应类型
     * @return 查询结果或可显示的故障状态
     */
    private <T> T query(Query<T> action, Function<String, T> unavailable) {
        var context = Easy4j.currentApplicationContext();
        RpcMonitorQuery reader = context == null ? null : context.getBeanProvider(RpcMonitorQuery.class).getIfUnique();
        if (reader == null) {
            return unavailable.apply("当前应用未启用 RPC 监控查询，请配置 easy4j.rpc-monitor.query.enabled");
        }
        try {
            return action.read(reader);
        } catch (Exception e) {
            LOG.warn("查询 RPC 监控库失败", e);
            return unavailable.apply("监控数据库暂时不可用");
        }
    }

    /**
     * 支持向控制器传递可报告数据库异常的查询操作。
     *
     * @param <T> 查询输出的响应类型
     */
    @FunctionalInterface
    private interface Query<T> {
        /**
         * 执行一次只读查询。
         *
         * @param reader 当前应用的监控查询对象
         * @return 可序列化的结果
         * @throws Exception 监控库连接或查询失败
         */
        T read(RpcMonitorQuery reader) throws Exception;
    }
}
