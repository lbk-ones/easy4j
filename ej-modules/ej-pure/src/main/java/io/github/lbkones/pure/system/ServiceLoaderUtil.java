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
package io.github.lbkones.pure.system;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/**
 * 按服务类型和类加载器缓存 SPI 提供者。调用方每次取得独立列表和新实例，
 * 提供者工厂方法自行决定是否共享实例。跨加载器的缓存使用弱引用，供插件卸载回收。
 */
public final class ServiceLoaderUtil {
    private static final ClassValue<ProviderCache> CACHES = new ClassValue<>() {
        /**
         * 创建随服务类型卸载回收的缓存。
         *
         * @param type 服务类型
         * @return 独立的服务缓存
         */
        @Override
        protected ProviderCache computeValue(Class<?> type) {
            return new ProviderCache();
        }
    };

    /**
     * 通过静态方法加载服务。
     */
    private ServiceLoaderUtil() {
    }

    /**
     * 使用当前线程的上下文加载器发现服务，并按发现顺序实例化。
     *
     * @param type 非空服务接口
     * @param <T> 服务类型
     * @return 可修改的服务实例列表
     */
    public static <T> List<T> loadList(Class<T> type) {
        return loadList(type, Thread.currentThread().getContextClassLoader());
    }

    /**
     * 使用指定加载器发现并实例化提供者，复用对应的发现结果。
     *
     * @param type 非空服务类型
     * @param loader 指定的类加载器，为空时使用系统类加载器
     * @param <T> 服务类型
     * @return 保留发现顺序的独立可修改列表
     * @throws ServiceConfigurationError 服务声明无效或实例化失败时抛出
     */
    @SuppressWarnings("unchecked")
    public static <T> List<T> loadList(Class<T> type, ClassLoader loader) {
        Objects.requireNonNull(type, "服务类型");
        ClassLoader effective = loader == null ? ClassLoader.getSystemClassLoader() : loader;
        List<ServiceLoader.Provider<T>> providers =
                (List<ServiceLoader.Provider<T>>) (List<?>) CACHES.get(type).get(type, effective);
        List<T> services = new ArrayList<>(providers.size());
        providers.forEach(provider -> services.add(provider.get()));
        return services;
    }

    /**
     * 清除指定服务类型的发现缓存，后续调用将重新发现提供者。
     *
     * @param type 非空服务类型
     */
    public static void clearCache(Class<?> type) {
        CACHES.remove(type);
    }

    /**
     * 缓存一个类型的发现结果。同一服务类的默认加载路径可无锁读取，
     * 跨加载器的首次发现受到实例锁保护，实例化始终在锁外执行。
     */
    private static final class ProviderCache {
        private volatile List<? extends ServiceLoader.Provider<?>> local;
        private final List<ForeignProviders> external = new ArrayList<>();

        /**
         * 获取服务和加载器对应的不可变提供者列表。
         *
         * @param type 非空服务类型
         * @param loader 本次发现使用的加载器
         * @return 共享的提供者列表
         */
        private List<? extends ServiceLoader.Provider<?>> get(Class<?> type, ClassLoader loader) {
            boolean localLoader = loader == type.getClassLoader();
            List<? extends ServiceLoader.Provider<?>> cached = local;
            if (localLoader && cached != null) {
                return cached;
            }
            synchronized (this) {
                if (localLoader) {
                    if (local == null) {
                        local = ServiceLoader.load(type, loader).stream().toList();
                    }
                    return local;
                }
                var iterator = external.iterator();
                while (iterator.hasNext()) {
                    ForeignProviders entry = iterator.next();
                    ClassLoader owner = entry.loader().get();
                    var providers = entry.providers().get();
                    if (owner == null || providers == null) {
                        iterator.remove();
                    } else if (owner == loader) {
                        return providers;
                    }
                }
                List<? extends ServiceLoader.Provider<?>> providers = ServiceLoader.load(type, loader).stream().toList();
                external.add(new ForeignProviders(new WeakReference<>(loader), new WeakReference<>(providers)));
                return providers;
            }
        }
    }

    /**
     * 记录跨加载器的发现结果，避免缓存反向强引用插件的服务实现和加载器。
     *
     * @param loader 非空加载器的弱引用
     * @param providers 提供者列表的弱引用
     */
    private record ForeignProviders(
            WeakReference<ClassLoader> loader,
            WeakReference<List<? extends ServiceLoader.Provider<?>>> providers) {
    }
}
