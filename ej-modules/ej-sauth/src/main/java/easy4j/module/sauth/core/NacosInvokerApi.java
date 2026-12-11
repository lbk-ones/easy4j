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
package easy4j.module.sauth.core;

import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.context.api.sca.Easy4jNacosInvokerApi;
import easy4j.module.sauth.core.loaduser.LoadUserByRpcDefault;

public class NacosInvokerApi {

    static volatile Easy4jNacosInvokerApi easy4jNacosInvokerApi;

    public static Easy4jNacosInvokerApi getEasy4jNacosInvokerApi(){
        if(easy4jNacosInvokerApi == null){
            synchronized (LoadUserByRpcDefault.class){
                if(easy4jNacosInvokerApi == null){
                    easy4jNacosInvokerApi = Easy4j.getContext().get(Easy4jNacosInvokerApi.class);
                }
            }
        }
        return easy4jNacosInvokerApi;
    }
}
