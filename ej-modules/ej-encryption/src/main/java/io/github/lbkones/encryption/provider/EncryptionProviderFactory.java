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
package io.github.lbkones.encryption.provider;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 加密提供者工厂，管理所有加密方式
 */
public class EncryptionProviderFactory {

    private static final Map<String, EncryptionProvider> providers = new ConcurrentHashMap<>();

    /**
     * 注册加密提供者
     */
    public static void register(String name, EncryptionProvider provider) {
        providers.put(name, provider);
    }

    /**
     * 获取加密提供者
     */
    public static EncryptionProvider get(String name) {
        EncryptionProvider encryptionProvider = providers.get(name);
        if (encryptionProvider == null) {
            encryptionProvider = providers.get(name.toLowerCase());
            if (encryptionProvider == null) {
                encryptionProvider = providers.get(name.toUpperCase());
            }
        }
        return encryptionProvider;
    }

    /**
     * 移除加密提供者
     */
    public static void remove(String name) {
        providers.remove(name);
    }

    /**
     * 获取所有加密提供者
     */
    public static Map<String, EncryptionProvider> getAll() {
        return new ConcurrentHashMap<>(providers);
    }
}
