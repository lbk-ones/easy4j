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


import io.github.lbkones.rpc.serializable.ISerializable;

/**
 * Kryo 5.x 支持 JDK 8~17+，4.x 仅支持 JDK 8+
 * Kryo 序列化（两端版本必须一致）
 * Java 专属，性能顶尖（比 Hessian 快 2~3 倍），体积极小，支持循环引用；
 * 要求：
 * 1、无参构造器
 * 2、getset
 */
public class KryoSerializable implements ISerializable {

    @Override
    public byte[] serializable(Object object) {
        if (object == null) {
            return new byte[0];
        }
        try (KryoInnerSerializer kryoInnerSerializer = KryoSerializerFactory.getInstance().get()) {
            return kryoInnerSerializer.serialize(object);
        }
    }

    @Override
    public <T> T deserializable(byte[] object, Class<T> tClass) {
        if (object == null || object.length == 0) {
            return null;
        }
        try (KryoInnerSerializer kryoInnerSerializer = KryoSerializerFactory.getInstance().get()) {
            return kryoInnerSerializer.deserialize(object);
        }
    }
}
