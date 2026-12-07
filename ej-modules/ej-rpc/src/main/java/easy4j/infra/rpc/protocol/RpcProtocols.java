package easy4j.infra.rpc.protocol;

import easy4j.infra.rpc.exception.RpcException;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * 协议实现目录。首次访问时加载内置实现和 SPI 实现，后续查找复用同一批实例。
 * 名称按小写规范化，重复名称会导致加载失败。
 */
public final class RpcProtocols {
    public static final String EASY4J = "easy4j";
    public static final String HTTP = "http";

    private RpcProtocols() {
    }

    private static class Holder {
        static final Map<String, RpcProtocol> PROTOCOLS = load();

        private static Map<String, RpcProtocol> load() {
            Map<String, RpcProtocol> protocols = new LinkedHashMap<>();
            add(protocols, new Easy4jProtocol());
            add(protocols, new HttpRpcProtocol());
            ServiceLoader.load(RpcProtocol.class).forEach(protocol -> add(protocols, protocol));
            return protocols;
        }

        private static void add(Map<String, RpcProtocol> protocols, RpcProtocol protocol) {
            String name = normalize(protocol.name());
            if (!name.matches("[a-z][a-z0-9+.-]*")) {
                throw new RpcException("Invalid RPC protocol name: " + name);
            }
            if (protocols.putIfAbsent(name, protocol) != null) {
                throw new RpcException("Duplicate RPC protocol: " + name);
            }
        }
    }

    public static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    public static RpcProtocol get(String name) {
        RpcProtocol protocol = Holder.PROTOCOLS.get(normalize(name));
        if (protocol == null) {
            throw new RpcException("Unsupported RPC protocol: " + name);
        }
        return protocol;
    }
}
