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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.orm.*;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;
import io.github.lbkones.dbaccess.orm.conditions.CompareOperator;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.dbaccess.orm.plugin.AbstractPlugin;
import io.github.lbkones.dbaccess.orm.plugin.TenantId;


/**
 * 租户操作，影响 增 删  改 查
 *
 * @author bokun.li
 */
public class TenantIdPlugin extends AbstractPlugin {

    @Override
    public String getName() {
        return "tenantIdPlugin";
    }

    /**
     * 仅处理 ORM 实体语句。原生 SQL 与联表投影没有唯一可推导的租户列，需由查询方显式约束。
     * 租户条件在每次生成 SQL 时附加，不回写业务构造器，避免分页或复用时跨请求串值。
     *
     * @param context 当前实体操作
     * @throws AccessException 租户表缺少当前租户或请求跨租户写入
     */
    @Override
    public void contextPrepared(RuntimeContext<?> context) {
        if (context.isSkipParseSql() || context.getSqlWrapper() != null) return;
        var config = context.getConfig();
        String table = context.getTableName();
        var ignored = config.getIgnoreTenantIdTables();
        var prefixes = config.getIgnoreTenantIdTablePrefix();
        if (ignored != null && ignored.stream().anyMatch(name -> StrUtil.equalsIgnoreCase(name, table))) return;
        if (prefixes != null && prefixes.stream().anyMatch(p -> StrUtil.startWithIgnoreCase(table, p))) return;
        for (var column : context.getColumnInfoList()) {
            String name = column.getColumnName();
            if ((column.getField() == null || !column.getField().isAnnotationPresent(TenantId.class))
                    && !StrUtil.equalsIgnoreCase(name, config.getGlobalTenantIdName())) continue;
            var provider = config.getIObtainTenantId();
            Object tenant = provider == null ? null : provider.getTenantId(context);
            if (tenant == null || tenant instanceof CharSequence text && StrUtil.isBlank(text.toString())
                    || context.getOperateType() == OperateType.TRUNCATE) {
                throw new AccessException("租户表操作需要有效的租户条件 " + table);
            }
            if (context.getOperateType() == OperateType.INSERT) {
                for (var field : context.getInsertFields()) {
                    if (!name.equals(field.getColumnName())) continue;
                    Object input = Wd.value(field.getColumnValue());
                    if (input != null && !input.toString().equals(tenant.toString())) {
                        throw new AccessException("不允许写入其他租户");
                    }
                    if (field.getField() == null) field.setColumnValue(tenant);
                    else Wd.setNewValue(field, tenant);
                }
                continue;
            }
            /*
             * 租户只参与过滤，不随实体全量更新。普通 SET 构造器也不能修改归属。
             */
            context.getUpdateFields().removeIf(field -> name.equals(field.getColumnName()));
            IWhere update = context.getAccess().getUpdate();
            if (update != null) {
                /*
                 * 自由 SET 片段无法可靠判定目标列，租户表仅接受按列赋值。
                 */
                var changes = update.getUpdate().flatMap(IWhere::getWhere)
                        .orElseThrow(() -> new AccessException("缺少更新字段")).getUpdateConditions();
                for (var change : changes) {
                    if (change.getOperator() == CompareOperator.UNKNOW
                            || StrUtil.equalsIgnoreCase(context.getAccessUtils().fn(change.getColumn()), name)) {
                        throw new AccessException("租户表不允许修改租户列或使用原始 SET 片段 " + name);
                    }
                }
            }
            context.restrict(name, tenant);
        }
    }
}
