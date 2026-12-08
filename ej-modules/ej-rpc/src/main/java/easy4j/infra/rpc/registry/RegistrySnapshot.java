package easy4j.infra.rpc.registry;

import java.util.Map;

/**
 * 一个订阅路径的完整状态及更新来源。
 *
 * @param values 节点完整路径与注册值
 * @param source 触发本次快照的后端操作
 */
public record RegistrySnapshot(Map<String, String> values, Source source) {
    /**
     * 来源用于发现日志和排查订阅恢复行为。
     */
    public enum Source {
        /**
         * 注册后的首次状态读取。
         */
        INITIAL,
        /**
         * JDBC 定时读取。
         */
        POLL,
        /**
         * Nacos 主动推送。
         */
        PUSH,
        /**
         * Nacos 重连后直接核对远端状态。
         */
        RECONNECT
    }
}
