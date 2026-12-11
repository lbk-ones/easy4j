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
package io.github.lbkones.pure.crypto;

import java.security.Provider;
import java.security.Security;

/**
 * 按需取得 Bouncy Castle Provider，供国密算法使用。
 * 已注册的 BC 优先使用，私有实例通过 JCA 的显式 Provider 参数传递。
 */
public final class BouncyCastleSupport {
    /**
     * 通过静态方法使用 Provider 支持。
     */
    private BouncyCastleSupport() {
    }

    /**
     * 判断可选 BC Provider 当前是否可用。
     *
     * @return 存在可用 Provider 时返回 true
     */
    public static boolean isAvailable() {
        return findProvider() != null;
    }

    /**
     * 取得当前 BC Provider。
     *
     * @return 已注册的 BC 或本模块惰性创建的实例
     * @throws CryptoException 运行时缺少 BC 或 Provider 无法初始化时抛出
     */
    public static Provider provider() {
        Provider provider = findProvider();
        if (provider == null) {
            throw new CryptoException("运行时缺少可选依赖 org.bouncycastle:bcprov-jdk18on");
        }
        return provider;
    }

    /**
     * 查找已注册的 Provider，否则使用惰性加载结果。
     *
     * @return BC Provider，未安装时返回 null
     */
    private static Provider findProvider() {
        Provider registered = Security.getProvider("BC");
        return registered != null ? registered : Holder.OPTIONAL;
    }

    /**
     * 延迟缓存类路径上的私有 Provider。
     */
    private static final class Holder {
        private static final Provider OPTIONAL = load();
    }

    /**
     * 从当前模块类加载器加载可选 Provider。类型不存在时保留 JDK 算法的使用能力。
     *
     * @return 新建的 Provider，未找到类型时返回 null
     */
    private static Provider load() {
        try {
            return Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider")
                    .asSubclass(Provider.class).getConstructor().newInstance();
        } catch (ClassNotFoundException ignored) {
            return null;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new CryptoException("初始化 Bouncy Castle Provider 失败", failure);
        }
    }
}
