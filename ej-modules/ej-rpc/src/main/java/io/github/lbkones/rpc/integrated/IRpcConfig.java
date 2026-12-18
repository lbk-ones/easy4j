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
package io.github.lbkones.rpc.integrated;

import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.integrated.config.RpcConfigCallbackFunction;

import java.util.List;
import java.util.Map;

public interface IRpcConfig {
    /**
     * 值变更 然后手动触发这个方法
     */
    void change(Map<String, String> newMap);

    /**
     * 批量值获取
     * @param keys
     */
    Map<String,String> get(List<String> keys);

    /**
     * 单个值获取
     * @param keys
     * @return 返回字符串
     */
    String get(String keys);

    /**
     * 获取客户端配置
     * @return
     */
    E4jRpcConfig getConfig();

    /**
     * 单个值订阅
     * @param key
     * @param configCallbackFunction
     * @return 返回字符串
     */
    String subscribe(String key, RpcConfigCallbackFunction configCallbackFunction);

    /**
     * 批量值监听
     * @param key
     * @param configCallbackFunction
     * @return 返回一个map
     */
    Map<String,String> subscribe(List<String> key, RpcConfigCallbackFunction configCallbackFunction);


}
