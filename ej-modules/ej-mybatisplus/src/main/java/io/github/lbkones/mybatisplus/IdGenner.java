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
package io.github.lbkones.mybatisplus;

import io.github.lbkones.pure.spring.SpringUtil;
import com.baomidou.mybatisplus.core.incrementer.DefaultIdentifierGenerator;
import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.seed.MybatisPlusSnowSeed;

public class IdGenner implements MybatisPlusSnowSeed, AutoRegisterContext {

    //public static final String idgenType = "snow";
    private static final DefaultIdentifierGenerator idGen = DefaultIdentifierGenerator.getInstance();

    public static IdentifierGenerator get(){
        return idGen;
    }

    @Override
    public String nextIdStr() {
        return String.valueOf(idGen.nextId(null));
    }

    @Override
    public long nextIdLong() {
        return idGen.nextId(null);
    }

    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        IdGenner bean = SpringUtil.getBean(IdGenner.class);
        easy4jContext.register(bean);
    }
}
