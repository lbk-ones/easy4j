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
package io.github.lbkones.dbaccess.orm.sql.dialect;

import io.github.lbkones.dbaccess.orm.RuntimeContext;
import io.github.lbkones.dbaccess.orm.runner.PsRes;

import java.util.function.Function;

/**
 * 特定的sql方言接口,主要包括，sql构建输出，执行逻辑
 *
 * @author bokun.li
 * @since 2.1.4
 */
public interface ISqlDialect extends Function<RuntimeContext<?>, PsRes> {

    boolean match(RuntimeContext<?> context);

    /**
     * sql构建方法,构建出来的sql会放到RuntimeContext里面去
     *
     * @param context
     * @return
     */
    String build(RuntimeContext<?> context);


    @Override
    default PsRes apply(RuntimeContext<?> runtimeContext) {
        return prepareStatementAndExe(runtimeContext);
    }

    /**
     * 重写这个方法 则替换掉 io.github.lbkones.dbaccess.orm.runner.JdbcUtils 这里面的逻辑
     *
     * @param runtimeContext the function argument
     * @return PsRes
     */
    PsRes prepareStatementAndExe(RuntimeContext<?> runtimeContext);
}
