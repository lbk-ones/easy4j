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
package io.github.lbkones.dbaccess.dll.op.impl.idx;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.dll.op.OpContext;

import java.util.List;

/**
 * refactor CommonIIdxHandler
 *
 * @author bokun.li
 * @date 2025/8/26
 * @see CommonIIdxHandler
 */
public class CommonOpDdlIndexImpl extends AbstractOpDdlIndex {


    // 需要额外实现的索引类型
    private final List<String> exclude = ListTs.asList();

    @Override
    public boolean match(OpContext opContext) {
        return !exclude.contains(opContext.getDbType());
    }
}
