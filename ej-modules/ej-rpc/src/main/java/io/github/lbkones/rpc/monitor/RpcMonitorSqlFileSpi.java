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
package io.github.lbkones.rpc.monitor;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.SqlFileSpi;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;

import java.util.List;

/**
 * 仅为写入主库的内置 JDBC 监控采集器声明迁移前置表。
 * 独立监控库、只读查询端和应用自定义存储由各自的生命周期管理。
 */
public final class RpcMonitorSqlFileSpi implements SqlFileSpi {

    /**
     * 对照采集器的启用条件和存储位置筛选实体组，不触发观测器或存储实例化。
     *
     * @return 主库内置监控需要的表组，否则为空
     */
    @Override
    public List<SqlFileEnums> collect() {
        var settings = Easy4j.getEjSysProperties().getRpc().getMonitor();
        var storage = settings.getStorage();
        if (!settings.isEnabled() || !settings.isCollect() || !settings.isInitializeSchema()
                || !SysConstant.RPC_MONITOR_STORAGE_JDBC.equalsIgnoreCase(storage.getType()) || StrUtil.isNotBlank(storage.getUrl())) {
            return List.of();
        }
        var context = Easy4j.currentApplicationContext();
        if (context != null && (context.getBeanNamesForType(RpcMonitorCollector.class, true, false).length == 0
                || context.getBeanNamesForType(RpcMetricStore.class, true, false).length > 0)) {
            return List.of();
        }
        return List.of(SqlFileEnums.DB_RPC_MONITOR);
    }

    /**
     * 监控实体保留在 RPC 模块内，数据库模块无需引用它们的实现。
     *
     * @param item 请求初始化的枚举项
     * @return 监控窗口和实例表，非监控项返回空列表
     */
    @Override
    public List<Class<?>> models(SqlFileEnums item) {
        return item == SqlFileEnums.DB_RPC_MONITOR
                ? List.of(RpcMonitorWindowRow.class, RpcMonitorInstanceRow.class) : List.of();
    }
}
