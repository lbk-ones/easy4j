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
package easy4j.infra.rpc.registry;

import io.github.lbkones.pure.text.StrUtil;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.enums.RegisterInfoType;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.registry.jdbc.ServiceManagement;
import easy4j.infra.rpc.serializable.SerializableFactory;
import easy4j.infra.rpc.utils.Host;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 读取和更新按服务名及实例地址保存的治理策略。
 * 本地缓存由注册中心订阅事件失效，并设置过期时间。对外返回策略副本，避免调用方改动缓存对象。
 */
@Slf4j
public class ServiceControl {
    public static final ServiceControl INSTANCE = new ServiceControl();
    private final Cache<String, Optional<ServiceManagement>> policies = Caffeine.newBuilder()
            .maximumSize(10000).expireAfterWrite(30, TimeUnit.SECONDS).build();

    private final SubscribeListener policyChanged = event -> policies.invalidate(event.path());

    private ServiceControl() {
    }

    public String getServiceKey(String name, Host host) {
        return RegisterInfoType.SERVICE.wrap(name, host);
    }

    public String getNodeKey(String name, Host host) {
        return RegisterInfoType.NODE.wrap(name, host);
    }

    public ServiceManagement get(String serviceName, Host host) {
        E4jRpcConfig config = IntegratedFactory.getConfig();
        return lookup(serviceName, host, config).orElseGet(() -> getDefault(serviceName, host));
    }

    public Optional<ServiceManagement> lookup(String service, Host host, E4jRpcConfig config) {
        if (StrUtil.isBlank(service) || host == null || host.getPort() <= 0 || config.getRegisterType() == RegisterType.NONE) {
            return Optional.empty();
        }
        try {
            Registry registry = RegistryFactory.get(config);
            return policies.get(getServiceKey(service, host), key -> {
                String parent = getServiceKey(service, null);
                registry.subscribe(parent, policyChanged);
                return Optional.ofNullable(read(registry, key));
            }).map(ServiceManagement::clone);
        } catch (RuntimeException e) {
            log.debug("Cannot read RPC policy for {} at {}", service, host, e);
            return Optional.empty();
        }
    }

    private ServiceManagement read(Registry registry, String key) {
        String json = registry.get(key);
        return StrUtil.isBlank(json) ? null : SerializableFactory.getJackson()
                .deserializable(json.getBytes(StandardCharsets.UTF_8), ServiceManagement.class);
    }

    public List<String> getAllService() {
        E4jRpcConfig config = IntegratedFactory.getConfig();
        if (config.getRegisterType() == RegisterType.NONE) {
            return Collections.emptyList();
        }
        return new ArrayList<>(RegistryFactory.get(config).children(RegisterInfoType.NODE.getRegisterPath()));
    }

    public List<Host> getAllServiceHost() {
        Set<Host> hosts = new LinkedHashSet<>();
        for (String service : getAllService()) {
            for (String address : RegistryFactory.get().children(getNodeKey(service, null))) {
                hosts.add(new Host(address));
            }
        }
        return new ArrayList<>(hosts);
    }

    public ServiceManagement getDefault(String serviceName, Host host) {
        ServiceManagement policy = new ServiceManagement();
        policy.setServiceName(serviceName);
        if (host != null) {
            policy.setHost(host.getIp());
            policy.setPort(host.getPort());
        }
        return policy;
    }

    public synchronized boolean control(String serviceName, Host host, Consumer<ServiceManagement> consumer) {
        E4jRpcConfig config = IntegratedFactory.getConfig();
        if (config.getRegisterType() == RegisterType.NONE || StrUtil.isBlank(serviceName)) {
            return false;
        }
        boolean updated = false;
        try {
            Registry registry = RegistryFactory.get(config);
            for (String address : registry.children(getNodeKey(serviceName, null))) {
                Host provider = new Host(address);
                if (host != null && !host.equals(provider)) {
                    continue;
                }
                String key = getServiceKey(serviceName, provider);
                ServiceManagement policy = read(registry, key);
                if (policy == null) {
                    policy = getDefault(serviceName, provider);
                }
                consumer.accept(policy);
                byte[] body = SerializableFactory.getJackson().serializable(policy);
                registry.put(key, new String(body, StandardCharsets.UTF_8), false);
                setCache(key, policy);
                updated = true;
            }
        } catch (RuntimeException e) {
            log.error("Cannot update RPC policy for " + serviceName, e);
            return false;
        }
        return updated;
    }

    public void setCache(String key, ServiceManagement policy) {
        policies.put(key, Optional.of(policy.clone()));
    }

    public void flushCache(ServiceManagement policy) {
        if (policy != null && policy.getHost() != null && policy.getPort() != null) {
            policies.invalidate(getServiceKey(policy.getServiceName(), new Host(policy.getHost(), policy.getPort())));
        }
    }

    public void clearCache() {
        policies.invalidateAll();
    }
}
