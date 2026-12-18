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
package io.github.lbkones.sauth.core;

import tools.jackson.core.type.TypeReference;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.context.api.sca.Easy4jNacosInvokerApi;
import io.github.lbkones.sauth.core.loaduser.LoadUserByRpcDefault;

/**
 * 旧版 Nacos 内部 HTTP 认证通道，统一校验和解包远程响应。
 */
public class NacosInvokerApi {

    /**
     * EasyResult 继承自 Map，直接反序列化时 data 仍为无类型的映射或列表。
     * 先校验业务码，再按调用方声明的元素类型转换，避免把映射强转为用户或会话。
     *
     * @param response 认证服务端返回的 JSON
     * @param type 数据部分的实际类型
     * @param <T> 数据类型
     * @return 已转换的业务数据，远程返回空时为空
     */
    public static <T> T readData(String response, TypeReference<T> type) {
        EasyResult<?> result = JacksonUtil.toObject(response, EasyResult.class);
        CheckUtils.checkRpcRes(result);
        return JacksonUtil.getMapper().convertValue(result.getData(), type);
    }

    static volatile Easy4jNacosInvokerApi easy4jNacosInvokerApi;

    /**
     * 按需获取原有注册中心提供的 HTTP 调用器。
     *
     * @return 可供并发请求复用的 Nacos 适配器
     */
    public static Easy4jNacosInvokerApi getEasy4jNacosInvokerApi() {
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
