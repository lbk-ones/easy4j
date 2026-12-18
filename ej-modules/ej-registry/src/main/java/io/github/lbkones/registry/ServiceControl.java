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
package io.github.lbkones.registry;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 查询服务实例并按地址管理治理策略。一个实例只服务一个注册客户端，共用该客户端的连接和订阅生命周期。
 * 订阅通知按路径淘汰本地缓存，短期缓存空结果以减少重复读取，调用方始终取得独立副本。
 */
@Slf4j
public final class ServiceControl {
    /**
     * 空策略与已配置策略共用缓存限额。订阅通知丢失时，写入后最多保留三十秒。
     */
    private static final int MAX_CACHED_POLICIES = 10_000;
    private static final long POLICY_CACHE_TTL_SECONDS = 30;

    private final Registry registry;
    private final Cache<String, Optional<ServiceManagement>> policies = Caffeine.newBuilder()
            .maximumSize(MAX_CACHED_POLICIES)
            .expireAfterWrite(POLICY_CACHE_TTL_SECONDS, TimeUnit.SECONDS)
            .build();
    private final SubscribeListener policyChanged = event -> policies.invalidate(event.path());

    /**
     * 将治理缓存与工厂当前持有的后端绑定。工厂关闭时统一释放订阅和缓存。
     *
     * @param registry 非空注册客户端
     */
    ServiceControl(Registry registry) {
        this.registry = registry;
    }

    /**
     * 按服务路径订阅一次策略更新并查询实例策略，查询失败时允许调用方使用本地默认值。
     *
     * @param service 逻辑服务名，空白值不查询
     * @param host 实例地址，空地址及未绑定端口不查询
     * @return 策略副本，无匹配或读取失败时返回空结果
     */
    public Optional<ServiceManagement> lookup(String service, RegistryAddress host) {
        if (StrUtil.isBlank(service) || host == null || host.getPort() <= 0) {
            return Optional.empty();
        }
        try {
            return policies.get(RegisterInfoType.SERVICE.wrap(service, host), key -> {
                registry.subscribe(RegisterInfoType.SERVICE.wrap(service, null), policyChanged);
                return Optional.ofNullable(read(key));
            }).map(ServiceManagement::clone);
        } catch (RuntimeException e) {
            log.debug("无法读取服务 {} 实例 {} 的治理策略", service, host, e);
            return Optional.empty();
        }
    }

    /**
     * 绕过本地缓存读取策略，防止修改时覆盖注册库中尚未收到订阅通知的更新。
     *
     * @param key 完整的策略路径
     * @return 当前策略，未写入时返回 null
     */
    private ServiceManagement read(String key) {
        String json = registry.get(key);
        return StrUtil.isBlank(json) ? null : JacksonUtil.toObject(json, ServiceManagement.class);
    }

    /**
     * 列出节点根路径下的所有服务，不包含策略目录。
     *
     * @return 当前后端中的服务名，无服务时为空列表
     */
    public List<String> getAllService() {
        return new ArrayList<>(registry.children(RegisterInfoType.NODE.getRegisterPath()));
    }

    /**
     * 遍历服务目录，按主机和端口去重。
     *
     * @return 当前注册的地址，保留首次出现顺序
     */
    public List<RegistryAddress> getAllServiceHost() {
        Set<RegistryAddress> hosts = new LinkedHashSet<>();
        for (String service : getAllService()) {
            for (String address : registry.children(RegisterInfoType.NODE.wrap(service, null))) {
                hosts.add(new RegistryAddress(address));
            }
        }
        return new ArrayList<>(hosts);
    }

    /**
     * 按实例顺序修改策略并持久化，串行化同一客户端的治理更新。跨实例更新不构成事务。
     *
     * @param serviceName 非空服务名
     * @param host 指定实例，传空时处理当前服务的全部实例
     * @param consumer 更新单个实例策略的回调，不能为空
     * @return 至少修改一个实例且未出现异常时为真，中途失败时已写入的实例不会回滚
     */
    public synchronized boolean control(String serviceName, RegistryAddress host, Consumer<ServiceManagement> consumer) {
        if (StrUtil.isBlank(serviceName)) {
            return false;
        }
        boolean updated = false;
        try {
            for (String address : registry.children(RegisterInfoType.NODE.wrap(serviceName, null))) {
                RegistryAddress provider = new RegistryAddress(address);
                if (host != null && !host.equals(provider)) {
                    continue;
                }
                String key = RegisterInfoType.SERVICE.wrap(serviceName, provider);
                ServiceManagement policy = read(key);
                if (policy == null) {
                    policy = new ServiceManagement();
                    policy.setServiceName(serviceName);
                    policy.setHost(provider.getIp());
                    policy.setPort(provider.getPort());
                }
                consumer.accept(policy);
                registry.put(key, JacksonUtil.toJsonContainNull(policy), false);
                setCache(key, policy);
                updated = true;
            }
        } catch (RuntimeException e) {
            log.error("更新服务 {} 的治理策略失败", serviceName, e);
            return false;
        }
        return updated;
    }

    /**
     * 写入策略副本，外部通知可以直接刷新单个已知实例的缓存。
     *
     * @param key 完整的策略路径
     * @param policy 非空策略快照
     */
    public void setCache(String key, ServiceManagement policy) {
        policies.put(key, Optional.of(policy.clone()));
    }

    /**
     * 关闭注册客户端时清空本地策略和空结果缓存。
     */
    public void clearCache() {
        policies.invalidateAll();
    }
}
