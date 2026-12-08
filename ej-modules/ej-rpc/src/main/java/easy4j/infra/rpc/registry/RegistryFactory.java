package easy4j.infra.rpc.registry;

import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.exception.RegistryException;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.registry.jdbc.JdbcOperate;
import easy4j.infra.rpc.registry.jdbc.JdbcRegistry;
import easy4j.infra.rpc.registry.nacos.NacosRegistry;
import easy4j.infra.rpc.server.DefaultServerNode;
import easy4j.infra.rpc.utils.RpcShutdown;

import java.io.IOException;

/**
 * 按 RPC 配置延迟创建注册中心，同一运行周期复用实例。
 * 关闭时释放后端资源，并清理依赖该后端的发现与治理缓存。
 */
public final class RegistryFactory {
    private static Registry registry;
    private static RegisterType type;

    private RegistryFactory() {
    }

    public static Registry get() {
        return get(IntegratedFactory.getConfig());
    }

    public static synchronized Registry get(E4jRpcConfig config) {
        RegisterType requested = config.getRegisterType();
        if (requested == RegisterType.NONE) {
            throw new RegistryException("RPC service discovery is disabled");
        }
        if (registry != null) {
            if (type != requested) {
                throw new RegistryException("Close the current RPC registry before changing its type");
            }
            return registry;
        }
        RpcShutdown.register();
        if (requested == RegisterType.JDBC) {
            registry = new JdbcRegistry(new JdbcOperate(config), config.getRegistryJdbcCheckPeriod());
        } else if (requested == RegisterType.NACOS) {
            try {
                Class.forName("com.alibaba.nacos.api.naming.NamingService");
                registry = new NacosRegistry(config.getRegistryNacos());
            } catch (ClassNotFoundException e) {
                throw new RegistryException("The Nacos RPC registry requires com.alibaba.nacos:nacos-client", e);
            }
        } else {
            throw new RegistryException("Unsupported RPC registry: " + requested);
        }
        type = requested;
        return registry;
    }

    public static void close() throws IOException {
        Registry current;
        synchronized (RegistryFactory.class) {
            current = registry;
            registry = null;
            type = null;
        }
        if (current != null) {
            try {
                current.close();
            } finally {
                DefaultServerNode.INSTANCE.clearDiscovery();
                ServiceControl.INSTANCE.clearCache();
            }
        }
    }
}
