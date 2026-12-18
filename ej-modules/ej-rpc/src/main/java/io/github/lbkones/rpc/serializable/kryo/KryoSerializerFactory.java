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
package io.github.lbkones.rpc.serializable.kryo;

import com.esotericsoftware.kryo.Kryo;
import com.esotericsoftware.kryo.Registration;
import com.esotericsoftware.kryo.util.Pool;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.serializable.SerializerSecurityRegistry;
import java.util.concurrent.ConcurrentHashMap;

public class KryoSerializerFactory {
    /**
     * 自定义类型的起始编号，避开 Kryo 自带的内置类型。
     */
    private static final int FIRST_CUSTOM_ID = 64;
    /**
     * 自定义类型的编号仅使用类名散列的低二十九位。
     */
    private static final int TYPE_HASH_MASK = 0x1fffffff;

    private static final KryoSerializerFactory FACTORY = new KryoSerializerFactory();
    private final Pool<Kryo> pool = new Pool<Kryo>(true, true, IntegratedFactory.getConfig().getKryoPoolMaxNum()) {
        protected Kryo create() {
            Kryo kryo = new Kryo();
            // 启用对象引用跟踪
            kryo.setReferences(true);
            // 必须注册
            kryo.setRegistrationRequired(true);
            SerializerSecurityRegistry.getAllowClassType().forEach(type -> register(kryo, type));
            register(kryo, ConcurrentHashMap.class);
            register(kryo, Object[].class);
            register(kryo, String[].class);
            return kryo;
        }
    };

    /**
     * 根据类名分配稳定编号，避免 JVM 初始状态或两端 DTO 集合不同导致编号漂移。发现编号冲突时终止初始化并报告类型。
     */
    private static void register(Kryo kryo, Class<?> type) {
        if (kryo.getClassResolver().getRegistration(type) != null) {
            return;
        }
        int id = FIRST_CUSTOM_ID + (type.getName().hashCode() & TYPE_HASH_MASK);
        Registration existing = kryo.getRegistration(id);
        if (existing != null) {
            throw new IllegalStateException("Kryo registration ID collision between " + type.getName()
                    + " and " + existing.getType().getName());
        }
        kryo.register(type, id);
    }

    private KryoSerializerFactory() {
    }

    public static KryoSerializerFactory getInstance() {
        return FACTORY;
    }

    public KryoInnerSerializer get() {
        return new KryoInnerSerializer(this.pool.obtain());
    }

    public void returnKryo(KryoInnerSerializer kryoSerializer) {
        if (kryoSerializer == null) {
            throw new IllegalArgumentException("kryoSerializer is null");
        } else {
            this.pool.free(kryoSerializer.getKryo());
        }
    }
}
