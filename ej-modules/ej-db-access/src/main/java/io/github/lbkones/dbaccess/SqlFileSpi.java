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
package io.github.lbkones.dbaccess;

import java.util.List;

/**
 * 模块声明需要在主库迁移前完成的建表项。实现由 SPI 发现并缓存，
 * 每次收集都应读取当前应用的配置，不保留应用、连接或数据源。
 *
 * @author bokun.li
 */
@FunctionalInterface
public interface SqlFileSpi {

    /**
     * 按依赖顺序列出当前应用启用的建表项，迁移阶段不能依赖业务 Bean 已完成初始化。
     *
     * @return 当前模块需要的脚本或实体组，模块未启用时返回空列表
     */
    List<SqlFileEnums> collect();

    /**
     * 解析由模块持有的实体组，使数据库模块无需反向依赖业务模块。
     * 子服务显式请求提前初始化时，也会按相同的枚举项解析实体；脚本项缺少目标方言脚本时，
     * 若提供了实体则使用动态 DDL 作为后备方案。
     *
     * @param item 需要解析的建表项
     * @return 按建表顺序排列的实体，其他模块的建表项返回空列表
     */
    default List<Class<?>> models(SqlFileEnums item) {
        return List.of();
    }
}
