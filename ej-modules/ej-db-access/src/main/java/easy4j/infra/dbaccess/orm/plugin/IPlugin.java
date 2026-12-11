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
package easy4j.infra.dbaccess.orm.plugin;

import easy4j.infra.dbaccess.orm.Access;
import easy4j.infra.dbaccess.orm.RuntimeContext;

import javax.sql.DataSource;

/**
 * 插件
 *
 * @author bokun.li
 */
public interface IPlugin {

    /**
     * 插件名称
     */
    String getName();

    /**
     * 插件初始化
     */
    void init(Access<?> access);

    /**
     * 获取新的数据源
     */
    DataSource getDataSource(Access<?> access);

    /**
     * 上下文准备完成
     */
    void contextPrepared(RuntimeContext<?> context);


    /**
     * 执行完单条sql之后
     */
    void beforeReturn(RuntimeContext<?> context);

    /**
     * 完成执行
     */
    void finish(RuntimeContext<?> context);

}
