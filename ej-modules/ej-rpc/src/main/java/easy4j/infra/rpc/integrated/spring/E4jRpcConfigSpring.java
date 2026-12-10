package easy4j.infra.rpc.integrated.spring;

import easy4j.infra.base.properties.RpcProperties;
import easy4j.infra.rpc.config.E4jRpcConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 保留 Spring 应用可注入的 RPC 运行时配置类型。配置来源为统一属性模型。
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class E4jRpcConfigSpring extends E4jRpcConfig {

    /**
     * 使用统一默认值构建运行时配置。
     */
    public E4jRpcConfigSpring() {
    }

    /**
     * 从应用环境已经绑定的 RPC 属性创建运行时配置。
     *
     * @param properties 统一 RPC 属性
     */
    E4jRpcConfigSpring(RpcProperties properties) {
        super(properties);
    }
}
