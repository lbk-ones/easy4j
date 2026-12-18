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

import io.github.lbkones.registry.jdbc.JdbcOperate;
import io.github.lbkones.registry.jdbc.JdbcRegistry;
import io.github.lbkones.registry.jdbc.RegistryConnections;
import io.github.lbkones.registry.nacos.NacosRegistry;

import javax.sql.DataSource;

import java.io.Closeable;
import java.io.IOException;

/**
 * 按配置创建同时支持路径和业务名的注册客户端。同一工厂内共享订阅和治理缓存。
 * 每个应用或独立注册库持有自己的工厂，调用方负责启动客户端并在结束时关闭工厂。
 * 创建、获取和关闭互斥，业务读写由具体后端管理并发。
 */
public final class RegistryFactory implements Closeable {
    /**
     * 保留可选 SDK 的类名字符串，在用户选择 Nacos 之前避免解析 SDK 类型。
     */
    private static final String NACOS_NAMING_SERVICE_CLASS = "com.alibaba.nacos.api.naming.NamingService";

    private Registry registry;
    private RegisterType type;
    private ServiceControl serviceControl;
    private boolean closing;

    /**
     * 创建尚未绑定后端的工厂。此时不会初始化数据库、Nacos SDK 或后台线程。
     */
    public RegistryFactory() {
    }

    /**
     * 指定业务命名空间与租期创建独立客户端，同时支持按路径注册和订阅。调用方持有并关闭返回值，
     * 同一进程内的 RPC 路径注册工厂与各个业务客户端互不共享连接生命周期。
     *
     * @param config 注册类型与后端连接设置，默认使用 JDBC
     * @param source 注册库数据源，Nacos 或显式配置 JDBC 地址时可以为空
     * @param namespace 业务命名空间，中心和执行节点必须一致
     * @param ttlMillis 节点租期，单位毫秒，必须为正数
     * @return 尚未启动的独立客户端
     * @throws RegistryException 类型不支持、缺少 SDK 或 JDBC 数据源
     */
    public static Registry createNodeRegistry(RegistryConfig config, DataSource source,
                                              String namespace, long ttlMillis) {
        return create(config, source == null ? null : () -> source, namespace, ttlMillis);
    }

    /**
     * 使用独立 JDBC 地址或 Nacos 连接参数创建客户端。
     *
     * @param config 非空注册配置，使用 JDBC 时须提供地址
     * @return 当前工厂拥有的客户端，首次使用前需要调用 start
     * @throws RegistryException 未指定后端、缺少连接信息或尝试切换正在使用的后端
     */
    public Registry get(RegistryConfig config) {
        return get(config, null);
    }

    /**
     * 选择当前后端，首次创建时显式 JDBC 地址优先于宿主连接。
     * 同一周期内针对相同后端返回原实例，更换连接参数需要先关闭工厂。
     *
     * @param config 非空的运行配置
     * @param fallback 未指定独立 JDBC 地址时借用的连接管理器，其他情况可为空
     * @return 当前工厂复用的注册客户端，首次使用前需要调用 start
     * @throws RegistryException 禁用了注册、后端不可用或在关闭前切换类型
     */
    public synchronized Registry get(RegistryConfig config, RegistryConnections fallback) {
        if (closing) {
            throw new RegistryException("注册中心正在关闭，请稍后重试");
        }
        RegisterType requested = config.getRegisterType();
        if (registry != null) {
            if (type != requested) {
                throw new RegistryException("切换后端前请先关闭当前注册中心");
            }
            return registry;
        }
        registry = create(
                config, fallback, RegistryConfig.DEFAULT_NODE_NAMESPACE, RegistryConfig.DEFAULT_NODE_TTL_MILLIS
        );
        type = requested;
        return registry;
    }

    /**
     * 两个入口共用后端选择和连接参数规则。只有选择 Nacos 时才校验可选 Naming SDK。
     *
     * @param config 后端类型及连接配置
     * @param fallback 未指定独立地址时使用的宿主连接管理器，Nacos 可为空
     * @param namespace 节点业务命名空间，不改变注册路径
     * @param ttlMillis 心跳租期，单位毫秒，必须为正数
     * @return 由调用方或工厂负责启动和关闭的独立注册客户端
     * @throws RegistryException 注册类型不可用、未指定 JDBC 连接或缺少 Nacos SDK
     */
    private static Registry create(RegistryConfig config, RegistryConnections fallback,
                                   String namespace, long ttlMillis) {
        RegisterType type = config.getRegisterType();
        if (type == null) {
            throw new RegistryException("未指定注册中心类型");
        }
        return switch (type) {
            case JDBC -> new JdbcRegistry(
                    new JdbcOperate(config, fallback), config.getRegistryJdbcCheckPeriod(), namespace, ttlMillis
            );
            case NACOS -> {
                try {
                    Class.forName(NACOS_NAMING_SERVICE_CLASS, false, RegistryFactory.class.getClassLoader());
                } catch (ClassNotFoundException e) {
                    throw new RegistryException("使用 Nacos 注册中心需要引入 com.alibaba.nacos:nacos-client", e);
                }
                yield new NacosRegistry(config.getRegistryNacos(), namespace, ttlMillis);
            }
            case NONE -> throw new RegistryException("未启用服务注册与发现");
        };
    }

    /**
     * 取得当前客户端独享的策略缓存与订阅，避免不同命名空间的同名服务相互覆盖。
     *
     * @return 与当前注册客户端绑定的服务治理入口
     * @throws RegistryException 尚未创建客户端或客户端已经由工厂关闭
     */
    public synchronized ServiceControl getServiceControl() {
        if (registry == null) {
            throw new RegistryException("请先创建注册中心客户端");
        }
        if (serviceControl == null) {
            serviceControl = new ServiceControl(registry);
        }
        return serviceControl;
    }

    /**
     * 释放后端连接、订阅和本工厂的治理缓存。允许重复关闭，下一次获取时重新创建客户端。
     *
     * @throws IOException 后端关闭失败，工厂仍解除对旧实例的引用
     */
    @Override
    public void close() throws IOException {
        Registry current;
        ServiceControl policies;
        synchronized (this) {
            if (registry == null) {
                return;
            }
            /*
             * 在锁内摘除本轮客户端。旧客户端完成临时节点清理前不得创建新客户端。
             */
            closing = true;
            current = registry;
            policies = serviceControl;
            registry = null;
            type = null;
            serviceControl = null;
        }
        /*
         * JDBC 轮询回调可能持有客户端锁并重新访问工厂。
         * 关闭后端必须在工厂锁外执行，避免等待回调时形成锁反转。
         */
        try {
            current.close();
        } catch (RegistryException failure) {
            throw new IOException("关闭注册中心失败", failure);
        } finally {
            try {
                if (policies != null) {
                    policies.clearCache();
                }
            } finally {
                synchronized (this) {
                    closing = false;
                }
            }
        }
    }
}
