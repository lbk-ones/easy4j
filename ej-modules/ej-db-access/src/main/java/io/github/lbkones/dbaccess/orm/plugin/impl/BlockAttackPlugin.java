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
 * 拒绝无业务过滤条件的修改、删除与清表。仅检查 ORM 条件结构，原生表达式的语义由调用方保证。
 */
public final class BlockAttackPlugin extends AbstractPlugin {
    /**
     * 返回供 easy4j.orm.plugins 选择的名称。
     *
     * @return 本插件注册名
     */
    @Override
    public String getName() {
        return "blockAttackPlugin";
    }

    /**
     * 拒绝无业务过滤条件的修改、删除与清表。仅检查 ORM 条件结构，原生表达式的语义由调用方保证。
     *
     * @param context 当前语句的执行上下文
     * @throws AccessException 操作或配置不满足限制
     */
    @Override
    public void beforeExecute(RuntimeContext<?> context) {
        var type = context.getAccess().getOperateType();
        if ((type.isUpdate() || type.isDelete()) && !context.isUserPredicate() && !context.isBatchIs()) {
            throw new AccessException("禁止无条件写操作 " + type + " " + context.getDotTableName());
        }
    }
}
