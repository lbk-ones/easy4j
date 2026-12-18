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
package io.github.lbkones.seed;

import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.context.ContextChannel;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.seed.LeafSeed;
import io.github.lbkones.context.api.seed.SnowSeed;

import java.util.Objects;

public class SeedContextChannel implements ContextChannel {
    public static Easy4jContext easy4jContext2;

    @Override
    public <T> T listener(String name, Class<T> aclass) {
        if (aclass == null) {
            return null;
        }
        if (SnowSeed.class == aclass || Objects.equals(name, getDefaultName(SnowSeed.class))) {
            return aclass.cast(CommonKey.getCommonKey());
        } else if (LeafSeed.class == aclass || Objects.equals(name, getDefaultName(LeafSeed.class))) {
            LeafSeed bean = SpringUtil.getBean(LeafSeed.class);
            return aclass.cast(bean);
        }
        return null;
    }

    @Override
    public void init(Easy4jContext easy4JContextThread2) {
        easy4jContext2 = easy4JContextThread2;
    }
}
