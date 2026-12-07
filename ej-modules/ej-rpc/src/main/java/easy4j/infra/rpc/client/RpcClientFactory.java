package easy4j.infra.rpc.client;

import easy4j.infra.rpc.integrated.IntegratedFactory;

/**
 * 管理默认 RPC 客户端。首次调用时按当前集成配置创建客户端，关闭后可在下一次调用时重新创建。
 */
public class RpcClientFactory {
    private static RpcClient client;

    public static synchronized RpcClient getClient() {
        if (client == null || client.isClosed()) {
            client = new RpcClient(IntegratedFactory.getConfig());
        }
        return client;
    }

    public static synchronized void close() {
        if (client != null) {
            client.close();
            client = null;
        }
    }
}
