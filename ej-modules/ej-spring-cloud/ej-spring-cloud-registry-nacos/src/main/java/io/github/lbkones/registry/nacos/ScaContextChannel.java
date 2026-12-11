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
package io.github.lbkones.registry.nacos;

import io.github.lbkones.pure.spring.SpringUtil;
import easy4j.infra.context.ContextChannel;
import easy4j.infra.context.Easy4jContext;
import easy4j.infra.context.api.sca.Easy4jNacosInvokerApi;
import org.springframework.web.client.RestTemplate;

public class ScaContextChannel implements ContextChannel {

    @Override
    public <T> T listener(String name, Class<T> aclass) {
        if (Easy4jNacosInvokerApi.class == aclass || getDefaultName(Easy4jNacosInvokerApi.class).equals(name)) {
            return aclass.cast(NamingServerInvoker.createByEnv(SpringUtil.getBean(RestTemplate.class)));
        }
        return null;
    }

    @Override
    public void init(Easy4jContext easy4JContextThread) {

    }
}
