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
package io.github.lbkones.idempotent;

import io.github.lbkones.context.api.idempotent.Easy4jIdempotentKeyGenerator;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 根据当前应用注册的组件名称选择幂等键生成器和存储，避免在不同应用间共享探测结果。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Component
public class IdempotentToolFactory {

    @Autowired
    private Map<String, Easy4jIdempotentKeyGenerator> keyGenerators;

    @Autowired
    private Map<String, Easy4jIdempotentStorage> storageServices;

    /**
     * 按注解指定的名称前缀获取请求键生成器。
     *
     * @param type 生成器名称前缀
     * @return 当前应用注册的生成器，未注册时返回空
     */
    public Easy4jIdempotentKeyGenerator getKeyGenerator(String type) {
        return keyGenerators.get(type + "KeyGenerator");
    }

    /**
     * 查找已经装配的存储。指定 Redis 时必须具备实际的存储组件，避免请求意外转用数据库。
     *
     * @param type 由注解或应用配置确定的存储类型
     * @return 对应的幂等存储，未注册的非 Redis 类型返回空
     * @throws IllegalStateException 已选择 Redis 但未注册对应存储
     */
    public Easy4jIdempotentStorage getStorage(StorageTypeEnum type) {
        Easy4jIdempotentStorage storage = storageServices.get(type.getType() + "IdempotentStorage");
        if (type == StorageTypeEnum.REDIS && storage == null) {
            throw new IllegalStateException("未注册 redisIdempotentStorage，请检查 ej-redis 和 easy4j.redis-enable");
        }
        return storage;
    }
}
