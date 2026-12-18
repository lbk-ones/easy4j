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

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.dbaccess.orm.*;
import io.github.lbkones.dbaccess.orm.conditions.wd.Wd;
import io.github.lbkones.dbaccess.orm.plugin.AbstractPlugin;
import io.github.lbkones.dbaccess.orm.plugin.LogicDelete;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 逻辑删除，只影响 增 删 查,删除会改为更新语句
 *
 * @author bokun.li
 */
public class LogicDeletePlugin extends AbstractPlugin {

    @Override
    public String getName() {
        return "logicDeletePlugin";
    }

    /**
     * 为插入补默认值，实体删除改成条件更新，读写均只作用于未删除记录。
     *
     * @param context 单次 SQL 上下文，不处理原生查询与联表投影
     */
    @Override
    public void contextPrepared(RuntimeContext<?> context) {
        List<AccessField> columnInfoList = context.getColumnInfoList();
        Access<?> access = context.getAccess();
        if (access == null) return;
        if (ListTs.isEmpty(columnInfoList)) return;
        OperateType operateType = context.getOperateType();
        // 更新和truncate不走这个逻辑
        if (context.isSkipParseSql() || context.getSqlWrapper() != null || operateType == OperateType.TRUNCATE) {
            return;
        }
        // save delete query
        List<AccessField> insertFields = context.getInsertFields();
        AccessUtils accessUtils = context.getAccessUtils();

        record Info(String name,Field field, LogicDelete logicDelete) {}

        Set<Info> deleteNameSet = new HashSet<>();
        for (AccessField accessField : columnInfoList) {
            Field field = accessField.getField();
            if (field == null) continue;
            // 逻辑删除
            boolean annotation2Present = field.isAnnotationPresent(LogicDelete.class);
            if (annotation2Present) {
                LogicDelete annotation = field.getAnnotation(LogicDelete.class);
                deleteNameSet.add(new Info(accessField.getColumnName(),accessField.getField(), annotation));
            }
        }
        // delete
        boolean isDelete = context.getOperateType() == OperateType.DELETE;
        if (isDelete && !deleteNameSet.isEmpty()) {
            context.setOperateType(OperateType.UPDATE);
            List<AccessField> list = new ArrayList<>();
            for (Info stringLogicDeletePair : deleteNameSet) {
                AccessField accessField = new AccessField();
                accessField.setField(stringLogicDeletePair.field());
                accessField.setColumnName(stringLogicDeletePair.name());
                String s = accessUtils.sqlNameEscape(stringLogicDeletePair.name(), context.getDialect(), false);
                accessField.setEscapeColumnName(s);
                LogicDelete value = stringLogicDeletePair.logicDelete();
                Object val;
                if (value.isNumber()) {
                    val = Convert.convert(Number.class, value.yes());
                } else {
                    val = value.yes();
                }
                Wd.setNewValue(accessField,val);
                list.add(accessField);
            }
            context.setUpdateFields(list);
        }
        for (Info s : deleteNameSet) {
            // 写入带默认值
            LogicDelete value = s.logicDelete();
            Object val;
            if (value.isNumber()) {
                val = Convert.convert(Number.class, value.no());
            } else {
                val = value.no();
            }
            // save
            for (AccessField insertField : insertFields) {
                String columnName1 = insertField.getColumnName();
                String key = s.name();
                if (StrUtil.equals(key, columnName1)) {
                    Object columnValue = insertField.getColumnValue();
                    // 说明手动赋值过了
                    if (columnValue != null) {
                        continue;
                    }
                    Wd.setNewValue(insertField, val);
                }
            }
            // 查询
            if (operateType != OperateType.INSERT) {
                context.restrict(s.name(), val);
            }
        }
    }
}
