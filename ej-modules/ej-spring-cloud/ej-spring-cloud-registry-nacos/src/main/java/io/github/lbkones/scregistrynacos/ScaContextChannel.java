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
package io.github.lbkones.scregistrynacos;

import io.github.lbkones.context.ContextChannel;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.sca.Easy4jNacosInvokerApi;
import io.github.lbkones.pure.spring.SpringUtil;

/**
 * 将 Easy4j 上下文的服务调用入口解析到当前容器的 Nacos 调用器。
 * SPI 不单独创建或持有客户端，服务发现关闭时允许其他通道处理。
 */
public class ScaContextChannel implements ContextChannel {

    /**
     * 按接口类型或注册名查找容器实例。
     *
     * @param name 请求的组件名称
     * @param aclass 调用方要求的类型，按名称查询时可为空
     * @param <T> 组件类型
     * @return 已注册的调用器，不匹配或未启用时返回 null
     */
    @Override
    public <T> T listener(String name, Class<T> aclass) {
        if (aclass != Easy4jNacosInvokerApi.class && !getDefaultName(Easy4jNacosInvokerApi.class).equals(name)) {
            return null;
        }
        var context = SpringUtil.getApplicationContext();
        if (context == null) {
            return null;
        }
        var invoker = context.getBeanProvider(NamingServerInvoker.class).getIfAvailable();
        if (aclass != null) {
            return aclass.isInstance(invoker) ? aclass.cast(invoker) : null;
        }
        /*
         * 仅按名称查询时，ContextPlugins 以 Object 接收结果，此处没有可调用 cast 的类型令牌。
         */
        @SuppressWarnings("unchecked")
        T byName = (T) invoker;
        return byName;
    }

    /**
     * 通道由 SPI 加载，注册工作由调用器在 Spring 初始化时完成。
     *
     * @param context 当前应用的 Easy4j 上下文
     */
    @Override
    public void init(Easy4jContext context) {
    }
}
