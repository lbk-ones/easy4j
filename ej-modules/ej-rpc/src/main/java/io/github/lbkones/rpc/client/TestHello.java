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
package io.github.lbkones.rpc.client;

import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.serializable.ISerializable;
import io.github.lbkones.rpc.serializable.SerializableFactory;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;

public class TestHello {

    public Map<String, Object> testHello(String input) {
        HashMap<String, Object> objectObjectHashMap = new HashMap<>();
        objectObjectHashMap.put("hello", input);
        objectObjectHashMap.put("hello2", input);
        return objectObjectHashMap;
    }


    public void testVoid(String input) {
        System.out.println("test void "+input);
    }


    public static String getCodeBase(Class<?> cls) {
        if (cls == null) {
            return null;
        } else {
            ProtectionDomain domain = cls.getProtectionDomain();
            if (domain == null) {
                return null;
            } else {
                CodeSource source = domain.getCodeSource();
                if (source == null) {
                    return null;
                } else {
                    URL location = source.getLocation();
                    return location == null ? null : location.getFile();
                }
            }
        }
    }
}
