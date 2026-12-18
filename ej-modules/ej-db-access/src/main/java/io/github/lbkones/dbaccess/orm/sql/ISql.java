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
package io.github.lbkones.dbaccess.orm.sql;

import io.github.lbkones.dbaccess.orm.RuntimeContext;

public interface ISql {

    <T> boolean match(RuntimeContext<T> runtimeContext);

    /**
     * 有方言则执行方言 没有则执行build
     * @param runtimeContext 上下文
     * @return sql字符串
     * @param <T> 反省约束
     */
    <T> String exe(RuntimeContext<T> runtimeContext);


    <T> String build(RuntimeContext<T> runtimeContext);

}
