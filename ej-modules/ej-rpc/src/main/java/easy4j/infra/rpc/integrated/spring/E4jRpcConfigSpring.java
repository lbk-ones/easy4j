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
package easy4j.infra.rpc.integrated.spring;

import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.rpc.config.E4jRpcConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 保留 Spring 应用可注入的 RPC 运行时配置类型。配置来源为统一属性模型。
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class E4jRpcConfigSpring extends E4jRpcConfig {

    /**
     * 使用统一默认值构建运行时配置。
     */
    public E4jRpcConfigSpring() {
    }

    /**
     * 从应用环境创建运行时配置。禁用自动建表时沿用无注册中心模式，
     * 一并跳过 JDBC 建表、订阅轮询和服务端定时心跳，保留直连和 Nacos。
     *
     * @param properties 当前应用绑定的全局配置和 RPC 属性
     */
    E4jRpcConfigSpring(EjSysProperties properties) {
        super(properties.getRpc(), properties.getDisabled().getDb().isAutoddl());
    }
}
