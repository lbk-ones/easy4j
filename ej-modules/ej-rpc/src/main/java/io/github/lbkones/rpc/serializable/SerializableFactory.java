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
package io.github.lbkones.rpc.serializable;

import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.serializable.kryo.KryoSerializable;

import java.lang.reflect.Type;

public class SerializableFactory {

    private static final class JacksonSerializableHolder {
        private static final JacksonSerializable jacksonSerializable = new JacksonSerializable();
    }
    private static final class HessionSerializableHolder {
        private static final HessionSerializable hessionSerializable = new HessionSerializable();
    }
    private static final class KryoSerializableHolder {
        private static final KryoSerializable kryoSerializable = new KryoSerializable();
    }

    public static ISerializable get() {
        return get(IntegratedFactory.getConfig());
    }

    public static ISerializable get(E4jRpcConfig config) {
        return get(config.getSerializableType());
    }

    /**
     * 按已校验的序列化类型获取共享编码器。
     */
    public static ISerializable get(SerializableType serializableType) {
        if (serializableType == SerializableType.JACKSON) {
            return JacksonSerializableHolder.jacksonSerializable;
        } else if (serializableType == SerializableType.HESSION) {
            return HessionSerializableHolder.hessionSerializable;
        } else if (serializableType == SerializableType.KRYO) {
            return KryoSerializableHolder.kryoSerializable;
        }
        throw new IllegalArgumentException("serializable type is not support" + serializableType);
    }

    public static ISerializable getJackson() {
        return JacksonSerializableHolder.jacksonSerializable;
    }
    public static Object convertJson(Object value, Type type) {
        return JacksonSerializableHolder.jacksonSerializable.convert(value, type);
    }

    public static ISerializable getHession() {
        return HessionSerializableHolder.hessionSerializable;
    }

    public static ISerializable getKryo() {
        return KryoSerializableHolder.kryoSerializable;
    }

}
