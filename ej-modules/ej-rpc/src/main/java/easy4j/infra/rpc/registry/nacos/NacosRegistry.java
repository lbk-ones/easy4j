package easy4j.infra.rpc.registry.nacos;

import cn.hutool.core.util.StrUtil;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.exception.NacosException;
import com.alibaba.nacos.api.naming.NamingFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import com.alibaba.nacos.api.naming.pojo.ListView;
import easy4j.infra.rpc.config.NacosRegistryConfig;
import easy4j.infra.rpc.enums.RegisterInfoType;
import easy4j.infra.rpc.exception.RegistryException;
import easy4j.infra.rpc.registry.PollingRegistry;
import easy4j.infra.rpc.utils.Host;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * 将 RPC 路径映射为 Nacos Naming 服务和实例。
 * 节点使用配置分组中的临时实例，治理配置使用分组名加 _POLICY 的持久实例。实例地址来自路径，注册值保存在实例元数据中。
 */
public class NacosRegistry extends PollingRegistry {
    private static final String VALUE = "easy4j.rpc.value";
    private static final int PAGE_SIZE = 100;
    private final NacosRegistryConfig config;
    private volatile NamingService naming;

    public NacosRegistry(NacosRegistryConfig config) {
        super(config.getCheckPeriod());
        this.config = config;
        if (config.getConnectTimeout() <= 0 || StrUtil.isBlank(config.getGroup())) {
            throw new IllegalArgumentException("Nacos registry requires a group and a positive connect timeout");
        }
    }

    @Override
    public synchronized void start() {
        if (naming == null) {
            if (StrUtil.isBlank(config.getServerAddr())) {
                throw new RegistryException("Configure easy4j.rpc.registry-nacos.server-addr");
            }
            Properties properties = new Properties();
            properties.setProperty(PropertyKeyConst.SERVER_ADDR, config.getServerAddr());
            setProperty(properties, PropertyKeyConst.NAMESPACE, config.getNamespace());
            setProperty(properties, PropertyKeyConst.USERNAME, config.getUsername());
            setProperty(properties, PropertyKeyConst.PASSWORD, config.getPassword());
            try {
                naming = NamingFactory.createNamingService(properties);
                connectUntilTimeout(Duration.ofMillis(config.getConnectTimeout()));
            } catch (NacosException | RuntimeException e) {
                try {
                    close();
                } catch (IOException closeError) {
                    e.addSuppressed(closeError);
                }
                throw new RegistryException("Cannot start the Nacos RPC registry", e);
            }
        }
        super.start();
    }

    private static void setProperty(Properties properties, String name, String value) {
        if (StrUtil.isNotBlank(value)) {
            properties.setProperty(name, value);
        }
    }

    @Override
    public boolean isConnected() {
        NamingService client = naming;
        return client != null && "UP".equalsIgnoreCase(client.getServerStatus());
    }

    @Override
    public String get(String key) {
        return snapshot(normalize(key)).get(normalize(key));
    }

    @Override
    public boolean exists(String key) {
        return get(key) != null;
    }

    @Override
    public void put(String key, String value, boolean deleteOnDisconnect) {
        Path path = new Path(key);
        Instance instance = path.instance();
        if (deleteOnDisconnect != path.node) {
            throw new RegistryException("Nacos RPC nodes are ephemeral and service policies are persistent");
        }
        instance.addMetadata(VALUE, Objects.requireNonNull(value, "value"));
        try {
            client().registerInstance(path.service, path.group, instance);
        } catch (NacosException e) {
            throw new RegistryException("Cannot register Nacos RPC key " + key, e);
        }
    }

    @Override
    public void delete(String key) {
        Path path = new Path(key);
        try {
            client().deregisterInstance(path.service, path.group, path.instance());
        } catch (NacosException e) {
            throw new RegistryException("Cannot remove Nacos RPC key " + key, e);
        }
    }

    @Override
    /**
     * 查询节点时只取健康实例；读取治理策略时包含全部持久实例。查询直接访问 Nacos，供轮询比较远端状态。
     */
    protected Map<String, String> snapshot(String key) {
        Path path = new Path(key);
        Map<String, String> values = new LinkedHashMap<>();
        try {
            for (String service : path.service == null ? services(path.group) : Collections.singletonList(path.service)) {
                List<Instance> instances = path.node
                        ? client().selectInstances(service, path.group, true, false)
                        : client().getAllInstances(service, path.group, false);
                for (Instance instance : instances) {
                    Host host = new Host(instance.getIp(), instance.getPort());
                    String value = instance.getMetadata().get(VALUE);
                    if (value != null && (path.host == null || path.host.equals(host))) {
                        values.put(path.type.wrap(service, host), value);
                    }
                }
            }
            return values;
        } catch (NacosException e) {
            throw new RegistryException("Cannot discover Nacos RPC key " + key, e);
        }
    }

    private List<String> services(String group) throws NacosException {
        List<String> services = new ArrayList<>();
        for (int page = 1; ; page++) {
            ListView<String> result = client().getServicesOfServer(page, PAGE_SIZE, group);
            services.addAll(result.getData());
            if (result.getData().isEmpty() || services.size() >= result.getCount()) {
                return services;
            }
        }
    }

    private NamingService client() {
        NamingService client = naming;
        if (client == null) {
            throw new RegistryException("Nacos RPC registry has not started");
        }
        return client;
    }

    @Override
    public synchronized void close() throws IOException {
        super.close();
        NamingService client = naming;
        naming = null;
        if (client != null) {
            try {
                client.shutDown();
            } catch (NacosException e) {
                throw new IOException("Cannot close Nacos RPC registry", e);
            }
        }
    }

    private class Path {
        final RegisterInfoType type;
        final boolean node;
        final String group;
        final String service;
        final Host host;

        Path(String path) {
            String[] segments = normalize(path).split("/", -1);
            if (segments.length < 3 || segments.length > 5 || !segments[0].isEmpty() || !"e4j".equals(segments[1])
                    || !("node".equals(segments[2]) || "service".equals(segments[2]))) {
                throw new RegistryException("Unsupported Nacos RPC path " + path);
            }
            node = "node".equals(segments[2]);
            type = node ? RegisterInfoType.NODE : RegisterInfoType.SERVICE;
            group = node ? config.getGroup() : config.getGroup() + "_POLICY";
            service = segments.length > 3 ? segments[3] : null;
            host = segments.length > 4 ? new Host(segments[4]) : null;
        }

        Instance instance() {
            if (StrUtil.isBlank(service) || host == null) {
                throw new RegistryException("A Nacos RPC instance requires a service and an address");
            }
            Instance instance = new Instance();
            instance.setIp(host.getIp());
            instance.setPort(host.getPort());
            instance.setEphemeral(node);
            return instance;
        }
    }
}
