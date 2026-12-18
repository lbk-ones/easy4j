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
package io.github.lbkones.dbaccess.orm;

import javax.sql.DataSource;

/**
 * 保存当前线程的临时路由。嵌套调用保存并恢复外层绑定，不向子线程传递请求数据。
 * 手动调用 set 的代码需要在 finally 中清理自己设置的路由。
 */
public final class ContextHolder {
    private static final ThreadLocal<Route> HOLDER = new ThreadLocal<>();

    /**
     * 一次操作的选择结果。方言只对持有连接的 ORM 配置有效。
     *
     * @param source 插件或调用方选择的数据源，空表示使用配置默认值
     * @param owner 当前操作的配置，手工路由时为空
     * @param dbType 已取得连接的真实方言，打开连接前为空
     */
    record Route(DataSource source, AccessConfig owner, String dbType) {
    }

    /**
     * 设置手动路由，空参数沿用原绑定。
     *
     * @param dataSource 要切换到的数据源
     */
    public static void set(DataSource dataSource) {
        if (dataSource != null) HOLDER.set(new Route(dataSource, null, null));
    }

    /**
     * 取得当前线程的覆盖数据源。
     *
     * @return 未切换时返回空
     */
    public static DataSource getDataSource() {
        Route route = HOLDER.get();
        return route == null ? null : route.source();
    }

    /**
     * 在进入下一层调用前保存现有路由。
     *
     * @return 当前绑定，未设置时为空
     */
    static Route current() {
        return HOLDER.get();
    }

    /**
     * 覆盖或恢复当前线程的路由，不持有历史调用栈。
     *
     * @param route 目标绑定，空值表示解除绑定
     */
    static void restore(Route route) {
        if (route == null) remove();
        else HOLDER.set(route);
    }

    /**
     * 清理当前线程的路由，避免线程池复用时读取上次请求的数据源。
     */
    public static void remove() {
        HOLDER.remove();
    }
}
