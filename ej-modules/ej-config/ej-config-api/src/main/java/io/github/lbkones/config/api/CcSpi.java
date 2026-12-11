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
package io.github.lbkones.config.api;

import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 各个子模块的配置中心实现
 */
public interface CcSpi {

    /**
     * 放入引导参数
     * @param bootParameters 引导参数 不能为空
     */
    void setBootParameters(Map<String, String> bootParameters);


    /**
     * 获取配置中心的真实配置
     */
    Map<String,Properties> getConfig();

    /**
     * 返回远端配置的预期加载顺序，供调用方预留属性源位置。
     *
     * @return 按配置顺序排列的数据标识列表
     */
    default List<String> getConfigOrder() {
        return List.of();
    }


    /**
     * 开启配置中心
     */
    void start();

    /**
     * 在给定环境中启动配置中心客户端；旧实现通过默认方法沿用其启动入口。
     *
     * @param environment 本次操作所属的 Spring 环境
     */
    default void start(Environment environment) {
        start();
    }


    /**
     * 销毁配置中心
     */
    void destroy();

    /**
     * 配置中心实现名称
     */
    String getName();

    /**
     * 变动返回
     * @return
     */
    void subscribe(ConfigChange configChange);

}
