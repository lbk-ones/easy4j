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
package io.github.lbkones.dbaccess.orm.plugin.impl;

import io.github.lbkones.dbaccess.orm.AccessException;
import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.plugin.AbstractPlugin;

/**
 * 按实例配置设置 JDBC 语句超时，取消能力取决于驱动。
 */
public final class QueryTimeoutPlugin extends AbstractPlugin {
    /**
     * 返回供 easy4j.orm.plugins 选择的名称。
     *
     * @return 本插件注册名
     */
    @Override
    public String getName() {
        return "queryTimeoutPlugin";
    }

    /**
     * 按实例配置设置 JDBC 语句超时，取消能力取决于驱动。
     *
     * @param context 当前语句的执行上下文
     * @throws AccessException 操作或配置不满足限制
     */
    @Override
    public void contextPrepared(RuntimeContext<?> context) {
        int seconds = context.getConfig().getQueryTimeoutSeconds();
        if (seconds < 1) throw new AccessException("查询超时秒数必须大于零");
        context.setQueryTimeoutSeconds(seconds);
    }
}
