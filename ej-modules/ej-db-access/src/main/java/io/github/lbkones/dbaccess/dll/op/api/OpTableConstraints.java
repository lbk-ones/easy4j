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
package io.github.lbkones.dbaccess.dll.op.api;

import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.op.OpContext;

import java.util.List;

/**
 * 提供表级约束、列顺序和表属性。每次操作使用选择器绑定的独立上下文。
 *
 * @author bokun.li
 * @date 2025/8/23
 */
public interface OpTableConstraints extends IOpContext, IOpMatch {

    /**
     * 判断当前表是否适用该方言的基础约束。
     *
     * @param opContext 当前连接的数据库信息
     * @return 支持该表的方言时返回真
     */
    @Override
    boolean match(OpContext opContext);

    /**
     * 决定物理列顺序，供建表和预览共用。普通关系库保持原始顺序。
     *
     * @param fields 模型中的列，不能为空，禁止修改原列表
     * @return 满足当前方言对键列位置要求的字段列表
     */
    default List<DDLFieldInfo> orderColumns(List<DDLFieldInfo> fields) {
        return fields;
    }

    /**
     * 获取表约束
     *
     * @return
     */
    List<String> getTableConstraints();

    /**
     * 获取表的属性 通常来说 是在 create table xx() 右括号后面的属性
     *
     * @return
     */
    List<String> getTableOptions();

    /**
     * 分区表相关
     * @return
     */
    List<String> getPartitionOptions();


}
