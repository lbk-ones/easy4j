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
package io.github.lbkones.rpc.enums;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.exception.RpcException;

public enum LbType {

    /**
     * 轮询
     */
    ROUND_ROBIN,

    /**
     * 加权轮询
     */
    WEIGHT_ROUND_BING,

    /**
     * 随机
     */
    RANDOM,

    /**
     * 性能最优
     */
    PERFORMANCE_BASED,

    /**
     * 最小连接数
     */
    LEAST_CONNECTIONS;

    public static LbType of(String name){
        LbType[] values = LbType.values();
        for (LbType value : values) {
            String name1 = value.name();
            if(StrUtil.equals(name1,name)){
                return value;
            }
        }
        throw new RpcException("not support the LoadBlance type "+name);
    }
}
