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
package io.github.lbkones.nacosdubbo3.hot;

import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * 保留旧版手动注册的处理器类型。配置更新直接写入环境，处理器不再扫描
 * Bean 或打印对象内容，防止启动期间输出配置中的凭据。
 *
 * @deprecated 通过 Spring Environment 读取最新配置即可。
 */
@Deprecated
public class PostBean implements BeanPostProcessor {

    /**
     * 兼容原有直接调用，无需收集业务对象。
     *
     * @param bean 已初始化的对象，不保留引用
     * @param beanName 对象名称
     */
    public void collector(Object bean, String beanName) {
    }
}
