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
package io.github.lbkones.rpc.integrated;

import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryException;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.ServiceControl;
import io.github.lbkones.registry.ServiceManagement;
import io.github.lbkones.registry.jdbc.JdbcOperate;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.integrated.config.DefaultRpcConfig;
import io.github.lbkones.rpc.server.DefaultServerNode;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.rpc.utils.RpcShutdown;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 对接 RPC 的主机配置、容器资源和共享注册服务。RPC 使用独立工厂，随 Spring 或 JVM 停机清理。
 *
 * @author bokun
 * @since 2.0.1
 */
@Slf4j
public class IntegratedFactory {
    /**
     * 按接口与实现类型缓存集成组件时预留的初始槽位数。
     */
    private static final int INITIAL_CACHE_CAPACITY = 128;

    private static final RegistryFactory REGISTRIES = new RegistryFactory();

    private static final Map<Class<?>, Object> serverInstanceInitCache = new ConcurrentHashMap<>(INITIAL_CACHE_CAPACITY);

    /**
     * 注册宿主提供的配置、连接管理或服务实例扩展，允许同一对象承担多项职责。
     *
     * @param integration 宿主实例，为空时忽略
     */
    public static void register(Object integration) {
        if (integration == null) {
            return;
        }
        for (Class<?> contract : new Class<?>[]{ServerInstanceInit.class, ConnectionManager.class, IRpcConfig.class}) {
            if (contract.isInstance(integration)) {
                serverInstanceInitCache.put(contract, integration);
                serverInstanceInitCache.put(integration.getClass(), integration);
            }
        }
    }

    /**
     * 容器关闭时撤销该实例名下的接口及实现类映射，不影响后续替换的实例。
     *
     * @param integration 待移除的宿主扩展，按对象身份比较
     */
    public static void unregister(Object integration) {
        serverInstanceInitCache.entrySet().removeIf(entry -> entry.getValue() == integration);
    }

    /**
     * 查找宿主显式注册的扩展，不提供默认实现。
     *
     * @param tClass 请求的扩展类型，非空
     * @param <T> 目标接口或实现类
     * @return 已注册的扩展
     * @throws IllegalArgumentException 没有匹配的扩展
     */
    public static <T> T get(Class<T> tClass) {
        return getOrDefault(tClass, () -> null);
    }

    /**
     * 优先按类型查找宿主扩展，兼容父接口及父类，未注册时才解析默认实例。
     *
     * @param tClass 请求的扩展类型，非空
     * @param function 缺少匹配项时取得默认实例的函数，默认实例不会存入容器映射
     * @param <T> 目标接口或实现类
     * @return 已注册的扩展或提供的默认实例
     * @throws IllegalArgumentException 没有匹配的扩展且没有默认值
     */
    public static <T> T getOrDefault(Class<T> tClass, Supplier<? extends T> function) {
        Object registered = serverInstanceInitCache.get(tClass);
        if (registered != null) {
            return tClass.cast(registered);
        }
        for (Object candidate : serverInstanceInitCache.values()) {
            if (tClass.isInstance(candidate)) {
                serverInstanceInitCache.putIfAbsent(tClass, candidate);
                return tClass.cast(candidate);
            }
        }
        T fallback = function.get();
        if (fallback == null) {
            throw new IllegalArgumentException("未注册 RPC 扩展 " + tClass.getName());
        }
        return fallback;
    }

    /**
     * 从配置中心中获取
     *
     * @return 当前集成提供的 IRpcConfig
     */
    public static IRpcConfig getRpcConfig() {
        return getOrDefault(IRpcConfig.class, () -> DefaultRpcConfig.INSTANCE);
    }

    /**
     * 获取系统配置
     *
     * @return 当前应用的 RPC 运行配置
     */
    public static E4jRpcConfig getConfig() {
        return getRpcConfig().getConfig();
    }

    /**
     * 使用宿主的运行配置取得 RPC 共享的注册客户端。
     *
     * @return 首次创建后由宿主启动的注册客户端
     * @throws RegistryException 未启用注册或后端选择无效
     */
    public static Registry getRegistry() {
        return getRegistry(getConfig());
    }

    /**
     * 将 RPC 的停机顺序和宿主数据源接入注册工厂。其他业务模块独立创建的工厂不受影响。
     *
     * @param config 当前服务端或客户端的非空运行配置
     * @return RPC 运行期间复用的注册客户端
     * @throws RegistryException 禁用注册、缺失可选依赖或启动后切换了后端
     */
    public static Registry getRegistry(E4jRpcConfig config) {
        RpcShutdown.register();
        return REGISTRIES.get(config, getConnectionManager());
    }

    /**
     * 为控制台只读查询选择与 RPC 相同的注册库，不启动新的轮询客户端。
     *
     * @return 借用和归还连接必须使用的同一个适配器
     */
    public static JdbcOperate getRegistryJdbc() {
        return new JdbcOperate(getConfig(), getConnectionManager());
    }

    /**
     * 获取当前 RPC 注册客户端对应的策略管理入口。
     *
     * @return 在本轮 RPC 生命周期内复用的治理缓存
     * @throws RegistryException 尚未创建注册客户端
     */
    public static ServiceControl getServiceControl() {
        return REGISTRIES.getServiceControl();
    }

    /**
     * 读取实例策略，直连请求以及注册中心短时不可用时沿用调用方的默认设置。
     *
     * @param service 逻辑服务名
     * @param host 提供者地址，允许为空
     * @param config 发起查询的 RPC 配置
     * @return 独立的策略副本，查询不到时返回空白策略
     */
    public static ServiceManagement getServiceManagement(String service, Host host, E4jRpcConfig config) {
        if (config.getRegisterType() == RegisterType.NONE || host == null) {
            return new ServiceManagement();
        }
        try {
            getRegistry(config);
            return getServiceControl().lookup(service, host).orElseGet(ServiceManagement::new);
        } catch (RuntimeException e) {
            log.debug("无法取得服务 {} 实例 {} 的注册策略", service, host, e);
            return new ServiceManagement();
        }
    }

    /**
     * 在心跳和客户端停止后释放 RPC 所有的注册资源，并清除引用旧后端的发现缓存。
     *
     * @throws IOException 注册后端关闭失败，发现缓存仍会清理
     */
    public static void closeRegistry() throws IOException {
        try {
            REGISTRIES.close();
        } finally {
            DefaultServerNode.INSTANCE.clearDiscovery();
        }
    }

    /**
     * 获取连接管理器
     *
     * @return 当前集成提供的 ConnectionManager
     */
    public static ConnectionManager getConnectionManager() {
        return IntegratedFactory.getOrDefault(ConnectionManager.class, () -> DefaultConnectionManager.INSTANCE);
    }

    /**
     * 获取实例获取器
     *
     * @return 当前集成提供的 ServerInstanceInit
     */
    public static ServerInstanceInit getServerInstanceInit() {
        return IntegratedFactory.getOrDefault(ServerInstanceInit.class, () -> DefaultServerInstanceInit.INSTANCE);
    }

}
